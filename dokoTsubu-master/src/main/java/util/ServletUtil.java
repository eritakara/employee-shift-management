package util;

import jakarta.servlet.http.HttpServletRequest;

public final class ServletUtil {
  private ServletUtil() { }

  public static String baseUrl(HttpServletRequest req) {
    String configured = System.getenv("APP_BASE_URL");
    if (configured == null || configured.isBlank()) configured = System.getProperty("APP_BASE_URL");
    if (configured != null && !configured.isBlank()) return configured.replaceAll("/+$", "");
    String appEnv = System.getenv("APP_ENV");
    if (appEnv == null || appEnv.isBlank()) appEnv = System.getProperty("APP_ENV", "");
    if ("production".equalsIgnoreCase(appEnv)) {
      throw new IllegalStateException("APP_BASE_URL is not configured");
    }
    int port = req.getServerPort();
    String portPart = ("http".equals(req.getScheme()) && port == 80) || ("https".equals(req.getScheme()) && port == 443) ? "" : ":" + port;
    return req.getScheme() + "://" + req.getServerName() + portPart + req.getContextPath();
  }

  /**
   * 再設定リンクを画面に直接表示する開発用機能を有効にするかどうか。
   * Host ヘッダー等のクライアント入力では判定せず、サーバー側設定
   * (SHIFTFLOW_DEV_LINKS=true) による明示的な有効化のみを許可する。
   * APP_ENV=production では設定に関わらず常に無効。
   */
  public static boolean devLinksEnabled() {
    return devLinksEnabled(setting("APP_ENV"), setting("SHIFTFLOW_DEV_LINKS"));
  }

  static boolean devLinksEnabled(String appEnv, String devLinks) {
    if ("production".equalsIgnoreCase(appEnv == null ? "" : appEnv.trim())) return false;
    return "true".equalsIgnoreCase(devLinks == null ? "" : devLinks.trim());
  }

  private static String setting(String name) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? System.getProperty(name) : value;
  }
}
