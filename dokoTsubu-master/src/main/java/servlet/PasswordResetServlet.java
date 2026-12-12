package servlet;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import service.AccountTokenService;
import service.RequestRateLimiter;
import util.ServletUtil;

/** パスワード再設定の申請 (/forgot) と、再設定・招待リンクからのパスワード設定 (/reset, /invite)。 */
@WebServlet(urlPatterns = {"/forgot", "/reset", "/invite"})
public class PasswordResetServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private static final long RESET_WINDOW_MILLIS = 15 * 60_000L;
  private static final int MAX_RATE_LIMIT_KEYS = 10_000;
  private static final RequestRateLimiter RESET_BY_IP = new RequestRateLimiter(5, RESET_WINDOW_MILLIS, MAX_RATE_LIMIT_KEYS);
  private static final RequestRateLimiter RESET_BY_EMAIL = new RequestRateLimiter(3, RESET_WINDOW_MILLIS, MAX_RATE_LIMIT_KEYS);
  private static final String FORGOT_PAGE = "/WEB-INF/jsp/forgot.jsp";
  private static final String RESET_PAGE = "/WEB-INF/jsp/reset.jsp";

  private final AccountTokenService tokens = new AccountTokenService();

  @Override
  protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
    req.setCharacterEncoding("UTF-8");
    if ("/forgot".equals(req.getServletPath())) {
      requestReset(req, res);
    } else {
      setPassword(req, res);
    }
  }

  @Override
  protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
    if ("/forgot".equals(req.getServletPath())) {
      ServletForwarding.forward(req, res, FORGOT_PAGE);
      return;
    }
    req.setAttribute("tokenValid", tokens.isValid(req.getParameter("token"), tokenType(req)));
    ServletForwarding.forward(req, res, RESET_PAGE);
  }

  private void requestReset(HttpServletRequest req, HttpServletResponse res) throws IOException {
    String emailKey = ServletForwarding.normalizedEmail(req.getParameter("email"));
    String ipKey = String.valueOf(req.getRemoteAddr());
    long now = System.currentTimeMillis();
    String token = null;
    if (!RESET_BY_IP.isBlocked(ipKey, now) && !RESET_BY_EMAIL.isBlocked(emailKey, now)) {
      RESET_BY_IP.record(ipKey, now);
      RESET_BY_EMAIL.record(emailKey, now);
      token = tokens.issue(req.getParameter("email"), "RESET", ServletUtil.baseUrl(req));
    }
    // 登録の有無にかかわらず同じ応答を返す
    req.setAttribute("sent", true);
    if (ServletUtil.devLinksEnabled() && token != null) req.setAttribute("devLink", req.getContextPath() + "/reset?token=" + token);
    ServletForwarding.forward(req, res, FORGOT_PAGE);
  }

  private void setPassword(HttpServletRequest req, HttpServletResponse res) throws IOException {
    try {
      if (tokens.consume(req.getParameter("token"), tokenType(req), req.getParameter("password"))) {
        req.setAttribute("complete", true);
      } else {
        req.setAttribute("error", "リンクが無効または期限切れです。");
      }
    } catch (IllegalArgumentException e) {
      req.setAttribute("error", e.getMessage());
    }
    ServletForwarding.forward(req, res, RESET_PAGE);
  }

  private static String tokenType(HttpServletRequest req) {
    return "/invite".equals(req.getServletPath()) ? "INVITE" : "RESET";
  }
}
