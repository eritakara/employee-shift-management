package servlet;

import dao.UserDAO;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import model.User;
import service.AuditService;

/** ログイン中ユーザー自身のアカウント設定 (表示言語・パスワード)。AuthenticationFilter で保護される。 */
@WebServlet(urlPatterns = {"/account"})
public class AccountServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private final UserDAO users = new UserDAO();

  @Override
  protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
    req.setCharacterEncoding("UTF-8");
    User user = (User) req.getSession().getAttribute("loginUser");
    String password = req.getParameter("password");
    if (password != null && !password.isEmpty()) {
      UserDAO.PasswordChangeResult result = users.changePassword(user.getId(), req.getParameter("currentPassword"), password);
      if (result != UserDAO.PasswordChangeResult.CHANGED) {
        req.getSession().setAttribute("error", result == UserDAO.PasswordChangeResult.TOO_SHORT
            ? "新しいパスワードは10文字以上で入力してください。"
            : "現在のパスワードが正しくありません。");
        res.sendRedirect(req.getContextPath() + "/app/account");
        return;
      }
      // セッション固定化対策: 認証情報が変わったのでセッションIDを再発行する
      req.changeSessionId();
      AuditService.record(user.getId(), "CHANGE_PASSWORD", "USER", String.valueOf(user.getId()), null, null);
    }
    String locale = req.getParameter("locale");
    if (locale != null) users.updateLocale(user.getId(), locale);
    req.getSession().setAttribute("loginUser", users.findById(user.getId()));
    AuditService.record(user.getId(), "UPDATE_ACCOUNT", "USER", String.valueOf(user.getId()), null, null);
    res.sendRedirect(req.getContextPath() + "/app/account?success=1");
  }

  @Override
  protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
    res.sendRedirect(req.getContextPath() + "/app/account");
  }
}
