package filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import util.CsrfTokens;

/** 回帰テスト(フェーズ3): CSRF 同期トークン、セッション Cookie 設定、Dockerfile の依存検証と非 root 実行。 */
public class CsrfProtectionTest {
  public static void main(String[] args) throws Exception {
    // --- CsrfFilter の振る舞い ---
    Map<String, Object> session = new HashMap<>();
    HttpServletRequest render = request("GET", session, Map.of());
    String token = CsrfTokens.token(render);
    check(token.length() >= 40, "token has enough entropy");
    check(token.equals(CsrfTokens.token(render)), "token is stable within a session");

    check(run("GET", session, Map.of()).chained, "GET passes without token");
    check(run("POST", session, Map.of("_csrf", token)).chained, "POST with valid token passes");
    Result missing = run("POST", session, Map.of());
    check(!missing.chained && missing.status == 403, "POST without token rejected with 403");
    Result wrong = run("POST", session, Map.of("_csrf", token + "x"));
    check(!wrong.chained && wrong.status == 403, "POST with wrong token rejected with 403");
    Result otherSession = run("POST", new HashMap<>(), Map.of("_csrf", token));
    check(!otherSession.chained && otherSession.status == 403, "token from another session rejected");
    Result noSession = run("POST", null, Map.of("_csrf", token));
    check(!noSession.chained && "/index.jsp".equals(noSession.redirect), "expired session redirected to login");

    // --- すべての POST フォームにトークンが入っていること ---
    // 各選択肢の先頭文字が重ならず、スクリプトレット内部も一意に決まる形にしてバックトラックの爆発を防ぐ
    Pattern form = Pattern.compile("<form(?:<%(?:[^%]|%(?!>))*+%>|[^<>])*+>", Pattern.CASE_INSENSITIVE);
    long started = System.nanoTime();
    form.matcher("<form<%" + "%><%".repeat(50_000)).find();
    check(System.nanoTime() - started < 2_000_000_000L, "form pattern runs in linear time on adversarial input");
    Pattern post = Pattern.compile("method\\s*=\\s*[\"']post[\"']", Pattern.CASE_INSENSITIVE);
    int postForms = 0;
    for (String jsp : new String[]{"src/main/webapp/index.jsp", "src/main/webapp/WEB-INF/jsp/app.jsp",
        "src/main/webapp/WEB-INF/jsp/forgot.jsp", "src/main/webapp/WEB-INF/jsp/reset.jsp"}) {
      String source = Files.readString(Path.of(jsp), StandardCharsets.UTF_8);
      Matcher m = form.matcher(source);
      while (m.find()) {
        if (!post.matcher(m.group()).find()) continue;
        postForms++;
        String after = source.substring(m.end(), Math.min(source.length(), m.end() + 90));
        check(after.startsWith("<input type=\"hidden\" name=\"_csrf\" value=\"<%=util.CsrfTokens.token(request)%>\">"),
            "POST form in " + jsp + " carries CSRF token: " + m.group());
      }
    }
    check(postForms >= 40, "found POST forms to check (" + postForms + ")");

    // --- セッション Cookie 設定 ---
    String webXml = Files.readString(Path.of("src/main/webapp/WEB-INF/web.xml"), StandardCharsets.UTF_8);
    check(webXml.contains("<secure>true</secure>"), "session cookie Secure configured");
    check(webXml.contains("<tracking-mode>COOKIE</tracking-mode>"), "URL session tracking disabled");

    // --- Dockerfile ---
    String dockerfile = Files.readString(Path.of("../Dockerfile"), StandardCharsets.UTF_8);
    check(dockerfile.contains("sha256sum -c -"), "downloaded jars are checksum-verified");
    for (String jar : new String[]{"postgresql-42.7.12.jar", "HikariCP-5.1.0.jar", "slf4j-api-2.0.12.jar"}) {
      check(Pattern.compile("[0-9a-f]{64} src/main/webapp/WEB-INF/lib/" + Pattern.quote(jar)).matcher(dockerfile).find(),
          "checksum pinned for " + jar);
    }
    check(dockerfile.contains("\nUSER shiftflow\n"), "container runs as non-root user");

    System.out.println("CsrfProtectionTest: all checks passed");
  }

  private record Result(boolean chained, int status, String redirect) { }

  private static Result run(String method, Map<String, Object> session, Map<String, String> params) throws Exception {
    boolean[] chained = {false};
    int[] status = {0};
    String[] redirect = {null};
    HttpServletResponse res = (HttpServletResponse) Proxy.newProxyInstance(
        CsrfProtectionTest.class.getClassLoader(), new Class<?>[]{HttpServletResponse.class}, (p, m, a) -> {
          switch (m.getName()) {
            case "sendError" -> status[0] = (Integer) a[0];
            case "sendRedirect" -> redirect[0] = (String) a[0];
            default -> { }
          }
          return null;
        });
    FilterChain chain = (rq, rs) -> chained[0] = true;
    new CsrfFilter().doFilter(request(method, session, params), res, chain);
    return new Result(chained[0], status[0], redirect[0]);
  }

  private static HttpServletRequest request(String method, Map<String, Object> attributes, Map<String, String> params) {
    HttpSession[] session = {attributes == null ? null : session(attributes)};
    return (HttpServletRequest) Proxy.newProxyInstance(
        CsrfProtectionTest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class}, (p, m, a) -> switch (m.getName()) {
          case "getMethod" -> method;
          case "getParameter" -> params.get((String) a[0]);
          case "getContextPath" -> "";
          case "getSession" -> {
            boolean create = a == null || (Boolean) a[0];
            if (session[0] == null && create) session[0] = session(new HashMap<>());
            yield session[0];
          }
          default -> null;
        });
  }

  private static HttpSession session(Map<String, Object> attributes) {
    return (HttpSession) Proxy.newProxyInstance(
        CsrfProtectionTest.class.getClassLoader(), new Class<?>[]{HttpSession.class}, (p, m, a) -> switch (m.getName()) {
          case "getAttribute" -> attributes.get((String) a[0]);
          case "setAttribute" -> attributes.put((String) a[0], a[1]);
          default -> null;
        });
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
