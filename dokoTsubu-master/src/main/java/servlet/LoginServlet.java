package servlet;

import dao.UserDAO;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import model.User;
import service.AuditService;
import service.RequestRateLimiter;
import util.SecurityLog;

/** ログインとログアウト。 */
@WebServlet(urlPatterns = {"/login", "/logout"})
public class LoginServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private static final long LOGIN_WINDOW_MILLIS = 5 * 60_000L;
  private static final int MAX_RATE_LIMIT_KEYS = 10_000;
  private static final RequestRateLimiter LOGIN_BY_IP = new RequestRateLimiter(20, LOGIN_WINDOW_MILLIS, MAX_RATE_LIMIT_KEYS);
  private static final RequestRateLimiter LOGIN_BY_IP_AND_EMAIL = new RequestRateLimiter(5, LOGIN_WINDOW_MILLIS, MAX_RATE_LIMIT_KEYS);
  private static final String LOGIN_PAGE = "/index.jsp";

  private final UserDAO users = new UserDAO();

  @Override
  protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
    req.setCharacterEncoding("UTF-8");
    if ("/logout".equals(req.getServletPath())) {
      logout(req, res);
    } else {
      login(req, res);
    }
  }

  @Override
  protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
    if ("/logout".equals(req.getServletPath())) {
      res.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
    } else {
      res.sendRedirect(req.getContextPath() + "/app/account");
    }
  }

  private void login(HttpServletRequest req, HttpServletResponse res) throws IOException {
    try {
      String emailKey = ServletForwarding.normalizedEmail(req.getParameter("email"));
      String ipKey = String.valueOf(req.getRemoteAddr());
      String attemptKey = ipKey + ":" + emailKey;
      long now = System.currentTimeMillis();
      if (LOGIN_BY_IP.isBlocked(ipKey, now) || LOGIN_BY_IP_AND_EMAIL.isBlocked(attemptKey, now)) {
        showError(req, res, "ログイン試行回数が上限に達しました。5分後に再試行してください。");
        return;
      }
      User user;
      try {
        user = users.authenticate(req.getParameter("email"), req.getParameter("password"));
      } catch (Throwable e) {
        SecurityLog.error("Authentication lookup failed", e);
        showError(req, res, "ログイン処理中にサーバーエラーが発生しました。");
        return;
      }
      if (user == null) {
        LOGIN_BY_IP.record(ipKey, now);
        LOGIN_BY_IP_AND_EMAIL.record(attemptKey, now);
        showError(req, res, "メールアドレスまたはパスワードが正しくありません。");
        return;
      }
      LOGIN_BY_IP_AND_EMAIL.clear(attemptKey);
      startSession(req, user);
      try {
        AuditService.record(user.getId(), "LOGIN", "USER", String.valueOf(user.getId()), null, null);
      } catch (Throwable e) {
        SecurityLog.warn("Login audit recording failed", e);
      }
      res.sendRedirect(req.getContextPath() + "/app/dashboard");
    } catch (Throwable t) {
      SecurityLog.error("Login request processing failed", t);
      showError(req, res, "システムエラーが発生しました。");
    }
  }

  /** セッション固定化対策: 既存セッションを破棄してから新しいセッションを作る。 */
  private static void startSession(HttpServletRequest req, User user) {
    HttpSession old = req.getSession(false);
    if (old != null) old.invalidate();
    HttpSession session = req.getSession(true);
    session.setAttribute("loginUser", user);
    session.setMaxInactiveInterval(30 * 60);
  }

  private static void logout(HttpServletRequest req, HttpServletResponse res) throws IOException {
    HttpSession session = req.getSession(false);
    if (session != null) {
      User user = (User) session.getAttribute("loginUser");
      if (user != null) AuditService.record(user.getId(), "LOGOUT", "USER", String.valueOf(user.getId()), null, null);
      session.invalidate();
    }
    res.sendRedirect(req.getContextPath() + LOGIN_PAGE);
  }

  private static void showError(HttpServletRequest req, HttpServletResponse res, String message) throws IOException {
    req.setAttribute("error", message);
    ServletForwarding.forward(req, res, LOGIN_PAGE);
  }
}
