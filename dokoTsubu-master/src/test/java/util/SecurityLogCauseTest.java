package util;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;

/** 本番ログに、秘密情報を含めずに接続失敗の原因 (例外の連鎖と SQLState) が出ることを確認する。 */
public class SecurityLogCauseTest {
  public static void main(String[] args) {
    SQLException auth = new SQLException("password authentication failed for user \"secret-user\"", "28P01");
    RuntimeException pool = new RuntimeException("Failed to initialize pool: jdbc:postgresql://secret-host/db", auth);
    IllegalStateException top = new IllegalStateException("Database initialization failed", pool);

    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    SecurityLog.write("ERROR", "Database initialization failed", top, true, new PrintStream(bytes, true, StandardCharsets.UTF_8));
    String log = bytes.toString(StandardCharsets.UTF_8);

    check(log.contains("type=IllegalStateException"), "top-level type kept");
    check(log.contains("causes=RuntimeException>SQLException[SQLState=28P01]"), "cause chain and SQLState logged: " + log);
    check(!log.contains("secret-user") && !log.contains("secret-host") && !log.contains("password authentication"),
        "messages (hosts, users) are not logged");
    check(SecurityLog.causeSummary(new RuntimeException("x")).isEmpty(), "no causes -> nothing appended");

    RuntimeException loopA = new RuntimeException("a");
    RuntimeException loopB = new RuntimeException("b", loopA);
    loopA.initCause(loopB);
    check(SecurityLog.causeSummary(loopA).split(">").length <= 8, "cyclic cause chain terminates");

    System.out.println("SecurityLogCauseTest: all checks passed");
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
