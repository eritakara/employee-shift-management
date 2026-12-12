package util;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * JSP の出力式 (&lt;%= ... %&gt;) に、エスケープされていない外部由来の値が入らないことを機械的に検査する。
 *
 * ルール: 出力式から「エスケープ関数 (e / HtmlEscaper.escape) と、エスケープ済みの値を返す app.jsp のヘルパー関数」
 * の呼び出しを取り除いた残りに、次のものが含まれていてはならない。
 *  - リクエスト由来の値 (getParameter / getHeader / getQueryString / getRequestURI / getAttribute / getCookies)
 *  - DB 行 (Map) の値。ただし数値の ID 列 ("id" と "*_id") は除く
 */
public class JspOutputEscapingTest {
  private static final Pattern EXPRESSION = Pattern.compile("<%=(.*?)%>", Pattern.DOTALL);
  private static final Pattern REQUEST_VALUE = Pattern.compile(
      "request\\s*\\.\\s*get(Parameter|ParameterValues|Header|QueryString|RequestURI|RequestURL|Attribute|Cookies)\\b");
  private static final Pattern MAP_VALUE = Pattern.compile("\\.get\\(\\s*\"([A-Za-z0-9_]+)\"\\s*\\)");
  private static final Pattern HELPER = Pattern.compile("private\\s+String\\s+([A-Za-z0-9_]+)\\s*\\(");
  /** 戻り値をエスケープしないことを許容する唯一の形 (固定のクラス名などを返す)。 */
  private static final Set<String> ESCAPING_CALLS = Set.of("e", "util.HtmlEscaper.escape", "HtmlEscaper.escape");

  public static void main(String[] args) throws Exception {
    Path webapp = Path.of("src/main/webapp");
    List<Path> jsps;
    try (Stream<Path> files = Files.walk(webapp)) {
      jsps = files.filter(p -> p.toString().endsWith(".jsp") || p.toString().endsWith(".jspf")).sorted().toList();
    }
    check(jsps.size() >= 5, "JSP files found");

    // app.jsp で宣言された String を返すヘルパー関数は、本体がエスケープ済みの値だけを返すことも確認する
    String appJsp = Files.readString(webapp.resolve("WEB-INF/jsp/app.jsp"), StandardCharsets.UTF_8);
    Set<String> safeCalls = new LinkedHashSet<>(ESCAPING_CALLS);
    Matcher helper = HELPER.matcher(appJsp);
    while (helper.find()) {
      String name = helper.group(1);
      String body = methodBody(appJsp, helper.end());
      for (String ret : returns(body)) {
        check(isSafeReturn(ret), "helper " + name + "() returns an escaped or constant value: return " + ret);
      }
      safeCalls.add(name);
    }
    check(safeCalls.contains("statusLabel") && safeCalls.contains("timestampLabel"), "app.jsp helpers discovered");

    List<String> violations = new ArrayList<>();
    int expressions = 0;
    for (Path jsp : jsps) {
      String source = Files.readString(jsp, StandardCharsets.UTF_8);
      Matcher m = EXPRESSION.matcher(source);
      while (m.find()) {
        expressions++;
        // 三項演算子の条件部は出力されないため、実際に出力される枝だけを検査する
        String residue = String.join(" ", outputs(stripNumericFormat(stripCalls(m.group(1), safeCalls))));
        String where = webapp.relativize(jsp) + ": <%=" + m.group(1).trim() + "%>";
        if (REQUEST_VALUE.matcher(residue).find() && !residue.contains("CsrfTokens.token(request)")) {
          violations.add("unescaped request value -> " + where);
        }
        Matcher value = MAP_VALUE.matcher(residue);
        while (value.find()) {
          String column = value.group(1);
          if (!column.equals("id") && !column.endsWith("_id")) violations.add("unescaped column \"" + column + "\" -> " + where);
        }
      }
    }
    check(expressions > 500, "JSP expressions scanned (" + expressions + ")");
    if (!violations.isEmpty()) throw new AssertionError("Unescaped JSP output:\n  " + String.join("\n  ", violations));

    // 検査ルール自体の自己テスト
    check(!stripCalls("e(row.get(\"name\"))", safeCalls).contains(".get("), "escaped value is stripped");
    check(stripCalls("row.get(\"name\")", safeCalls).contains(".get(\"name\")"), "raw value is kept");
    check(stripCalls("editing?e(selected.get(\"email\")):\"\"", safeCalls).indexOf("email") < 0, "escaped branch of ternary is stripped");
    check(outputs("a.get(\"x\")==null?\"-\":b.get(\"y\")").equals(List.of("\"-\"", "b.get(\"y\")")), "ternary condition excluded from outputs");
    check(outputs("c?(en?\"A\":\"B\"):d?\"x\":row.get(\"note\")").contains("row.get(\"note\")"), "nested ternary outputs collected");
    check(stripNumericFormat("String.format(\"%.1f\",s.get(\"h\"))").equals("SAFE"), "numeric format is safe");
    check(stripNumericFormat("String.format(\"%s\",s.get(\"h\"))").contains("get"), "string format is not safe");
    check(!isSafeReturn("String.valueOf(value)"), "raw helper return is rejected");
    check(isSafeReturn("e(value)") && isSafeReturn("\"day\"") && isSafeReturn("en ? \"Day\" : \"日勤\""), "safe helper returns accepted");

    System.out.println("JspOutputEscapingTest: all checks passed (" + expressions + " expressions)");
  }

  /** %s を含まない String.format は数値・日付の整形のみなので安全とみなす。 */
  static String stripNumericFormat(String expression) {
    StringBuilder out = new StringBuilder();
    int i = 0;
    Pattern start = Pattern.compile("String\\.format\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    Matcher m = start.matcher(expression);
    while (m.find(i)) {
      if (m.group(1).contains("%s")) {
        out.append(expression, i, m.end());
        i = m.end();
        continue;
      }
      int end = closingParen(expression, m.start() + "String.format".length());
      out.append(expression, i, m.start()).append("SAFE");
      i = end + 1;
    }
    return out.append(expression.substring(i)).toString();
  }

  /** 出力されうる部分式の一覧。最上位の三項演算子 c ? a : b なら a と b (再帰)、それ以外は式全体。 */
  static List<String> outputs(String expression) {
    int question = topLevel(expression, '?', 0);
    if (question < 0) return List.of(expression);
    int colon = matchingColon(expression, question + 1);
    List<String> result = new ArrayList<>(outputs(expression.substring(question + 1, colon)));
    result.addAll(outputs(expression.substring(colon + 1)));
    return result;
  }

  private static int topLevel(String s, char target, int from) {
    int depth = 0;
    boolean inString = false;
    for (int i = from; i < s.length(); i++) {
      char c = s.charAt(i);
      if (inString) { if (c == '\\') i++; else if (c == '"') inString = false; continue; }
      if (c == '"') inString = true;
      else if (c == '(') depth++;
      else if (c == ')') depth--;
      else if (c == target && depth == 0) return i;
    }
    return -1;
  }

  private static int matchingColon(String s, int from) {
    int depth = 0, nested = 0;
    boolean inString = false;
    for (int i = from; i < s.length(); i++) {
      char c = s.charAt(i);
      if (inString) { if (c == '\\') i++; else if (c == '"') inString = false; continue; }
      if (c == '"') inString = true;
      else if (c == '(') depth++;
      else if (c == ')') depth--;
      else if (depth == 0 && c == '?') nested++;
      else if (depth == 0 && c == ':' && nested-- == 0) return i;
    }
    throw new IllegalArgumentException("Ternary without ':' : " + s);
  }

  /** 安全な関数呼び出し name( ... ) を、対応する括弧まで含めて取り除く。 */
  static String stripCalls(String expression, Set<String> safeCalls) {
    StringBuilder out = new StringBuilder();
    int i = 0;
    while (i < expression.length()) {
      String matched = null;
      if (i == 0 || !Character.isJavaIdentifierPart(expression.charAt(i - 1)) && expression.charAt(i - 1) != '.') {
        for (String name : safeCalls) {
          if (expression.startsWith(name + "(", i) && (matched == null || name.length() > matched.length())) matched = name;
        }
      }
      if (matched == null) {
        out.append(expression.charAt(i++));
        continue;
      }
      int end = closingParen(expression, i + matched.length());
      out.append("SAFE");
      i = end + 1;
    }
    return out.toString();
  }

  private static int closingParen(String s, int open) {
    int depth = 0;
    boolean inString = false;
    for (int i = open; i < s.length(); i++) {
      char c = s.charAt(i);
      if (inString) {
        if (c == '\\') i++;
        else if (c == '"') inString = false;
      } else if (c == '"') {
        inString = true;
      } else if (c == '(') {
        depth++;
      } else if (c == ')' && --depth == 0) {
        return i;
      }
    }
    throw new IllegalArgumentException("Unbalanced parentheses: " + s);
  }

  private static String methodBody(String source, int afterName) {
    int open = source.indexOf('{', afterName);
    int depth = 0;
    for (int i = open; i < source.length(); i++) {
      if (source.charAt(i) == '{') depth++;
      else if (source.charAt(i) == '}' && --depth == 0) return source.substring(open + 1, i);
    }
    throw new IllegalArgumentException("Unbalanced braces");
  }

  private static List<String> returns(String body) {
    List<String> result = new ArrayList<>();
    Matcher m = Pattern.compile("\\breturn\\s+(.*?);").matcher(body);
    while (m.find()) result.add(m.group(1).trim());
    return result;
  }

  /** ヘルパーの戻り値として許可する形: エスケープ関数・他のヘルパーの結果、文字列リテラル、数値のみから作る文字列。 */
  static boolean isSafeReturn(String expression) {
    String residue = expression
        .replaceAll("\"(?:[^\"\\\\]|\\\\.)*\"", "LIT")
        .replaceAll("\\b(e|util\\.HtmlEscaper\\.escape|[a-z][A-Za-z]*Label|leaveUnitLabel)\\(", "SAFE(");
    if (residue.matches("(?s).*\\b(value|text|code|name|status|key|description|note)\\b(?!\\s*[=!]=).*")) {
      // 変数を返している場合は、SAFE(...) の引数か比較・条件にだけ現れていること
      String outside = stripCalls(residue, Set.of("SAFE"));
      return !outside.matches("(?s).*\\b(value|text|code|name|status|key|description|note)\\b(?!\\s*[=!]=|\\s*\\)?\\s*\\?).*")
          || outside.matches("(?s)[^?]*\\?\\s*(LIT|SAFE)\\s*:\\s*(LIT|SAFE)\\s*");
    }
    return true;
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
