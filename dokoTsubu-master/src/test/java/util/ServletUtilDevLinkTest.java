package util;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 回帰テスト: パスワード再設定リンク(devLink)の表示可否をクライアント入力(Host ヘッダー)で
 * 判定していたため、Host: localhost を送るだけで任意ユーザーの再設定トークンが取得できた問題。
 */
public class ServletUtilDevLinkTest {
  public static void main(String[] args) throws Exception {
    check(!ServletUtil.devLinksEnabled(null, null), "disabled by default");
    check(!ServletUtil.devLinksEnabled("", ""), "disabled when blank");
    check(!ServletUtil.devLinksEnabled("development", null), "development alone does not enable");
    check(!ServletUtil.devLinksEnabled("production", "true"), "never enabled in production");
    check(!ServletUtil.devLinksEnabled(" Production ", "TRUE"), "production check is case/space insensitive");
    check(!ServletUtil.devLinksEnabled(null, "yes"), "only literal true enables");
    check(ServletUtil.devLinksEnabled(null, "true"), "explicit opt-in enables outside production");
    check(ServletUtil.devLinksEnabled("development", " TRUE "), "explicit opt-in enables in development");

    // 現在のプロセスに設定がない限り、実行時判定も無効であること
    if (System.getenv("SHIFTFLOW_DEV_LINKS") == null) {
      System.clearProperty("SHIFTFLOW_DEV_LINKS");
      check(!ServletUtil.devLinksEnabled(), "runtime default is disabled");
      System.setProperty("SHIFTFLOW_DEV_LINKS", "true");
      boolean prodEnv = "production".equalsIgnoreCase(System.getenv("APP_ENV"));
      check(ServletUtil.devLinksEnabled() == !prodEnv, "runtime reads system property");
      System.clearProperty("SHIFTFLOW_DEV_LINKS");
    }

    // devLink の判定に Host ヘッダー由来の値を使っていないこと (静的検査)
    Path auth = Path.of("src/main/java/servlet/PasswordResetServlet.java");
    Path util = Path.of("src/main/java/util/ServletUtil.java");
    if (Files.exists(auth) && Files.exists(util)) {
      String authSrc = Files.readString(auth, StandardCharsets.UTF_8);
      check(!authSrc.contains("isLocal("), "PasswordResetServlet does not use Host-based isLocal");
      check(authSrc.contains("ServletUtil.devLinksEnabled() && token"), "devLink gated by server-side setting");
      String devLinkMethod = Files.readString(util, StandardCharsets.UTF_8).split("devLinksEnabled\\(\\) \\{", 2)[1].split("\\n  }", 2)[0];
      check(!devLinkMethod.contains("getServerName") && !devLinkMethod.contains("getHeader"), "devLink check ignores request headers");
    }
    System.out.println("ServletUtilDevLinkTest passed");
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
