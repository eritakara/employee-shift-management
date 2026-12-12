package servlet;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;

/** 認証系サーブレットの共通処理。 */
final class ServletForwarding {
  private ServletForwarding() { }

  static void forward(HttpServletRequest req, HttpServletResponse res, String jsp) throws IOException {
    try {
      req.getRequestDispatcher(jsp).forward(req, res);
    } catch (ServletException e) {
      throw new IOException(e);
    }
  }

  static String normalizedEmail(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }
}
