package filter;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import util.CsrfTokens;

/**
 * すべての POST に CSRF 同期トークンを要求する。SameSitePostFilter (Origin / Sec-Fetch-Site 検査) と併用する多層防御。
 * セッションが切れている場合はトークンを照合できないため、403 ではなくログイン画面へ戻す。
 */
@WebFilter("/*")
public class CsrfFilter implements Filter {
  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    HttpServletRequest req = (HttpServletRequest) request;
    HttpServletResponse res = (HttpServletResponse) response;
    if (!"POST".equalsIgnoreCase(req.getMethod())) {
      chain.doFilter(request, response);
      return;
    }
    // multipart 等でパラメータが読めない場合も拒否される (現状 multipart フォームはない)
    req.setCharacterEncoding("UTF-8");
    if (CsrfTokens.isValid(req)) {
      chain.doFilter(request, response);
      return;
    }
    if (req.getSession(false) == null) {
      res.sendRedirect(req.getContextPath() + "/index.jsp");
      return;
    }
    res.sendError(HttpServletResponse.SC_FORBIDDEN, "Invalid CSRF token");
  }
}
