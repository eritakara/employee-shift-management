package util;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** セッションに紐づく CSRF 同期トークン。POST フォームには hidden 項目 {@value #PARAMETER} で埋め込む。 */
public final class CsrfTokens {
  public static final String PARAMETER = "_csrf";
  static final String SESSION_KEY = "csrfToken";
  private static final SecureRandom RANDOM = new SecureRandom();

  private CsrfTokens() { }

  /** フォーム描画用。セッションがなければ作成し、トークンを発行する。 */
  public static String token(HttpServletRequest req) {
    HttpSession session = req.getSession(true);
    Object existing = session.getAttribute(SESSION_KEY);
    if (existing instanceof String value && !value.isEmpty()) return value;
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    String created = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    session.setAttribute(SESSION_KEY, created);
    return created;
  }

  public static boolean isValid(HttpServletRequest req) {
    HttpSession session = req.getSession(false);
    if (session == null) return false;
    Object expected = session.getAttribute(SESSION_KEY);
    return matches(expected instanceof String value ? value : null, req.getParameter(PARAMETER));
  }

  static boolean matches(String expected, String provided) {
    if (expected == null || expected.isEmpty() || provided == null || provided.isEmpty()) return false;
    return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
  }
}
