package util;

import java.io.PrintStream;

public final class SecurityLog {
  private SecurityLog() { }

  public static void error(String operation, Throwable error) {
    write("ERROR", operation, error, isProduction(), System.err);
  }

  public static void warn(String operation, Throwable error) {
    write("WARN", operation, error, isProduction(), System.err);
  }

  public static void write(String level, String operation, Throwable error,
      boolean production, PrintStream output) {
    String safeLevel = "WARN".equals(level) ? "WARN" : "ERROR";
    String safeOperation = safeOperation(operation);
    String errorType = error == null ? "UnknownError" : error.getClass().getSimpleName();
    output.println("[" + safeLevel + "] " + safeOperation + " (type=" + errorType + causeSummary(error) + ")");
    if (!production && error != null) error.printStackTrace(output);
  }

  /**
   * 原因の連鎖を「例外クラス名」と「SQLState」だけで要約する。メッセージは接続先やユーザー名を含みうるため出力しない。
   * 例: ", causes=PoolInitializationException>PSQLException[SQLState=28P01]" (28P01 = パスワード不一致)
   */
  static String causeSummary(Throwable error) {
    if (error == null) return "";
    StringBuilder chain = new StringBuilder();
    java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    Throwable current = error.getCause();
    while (current != null && seen.add(current) && seen.size() <= 8) {
      if (chain.length() > 0) chain.append('>');
      chain.append(current.getClass().getSimpleName());
      if (current instanceof java.sql.SQLException sql && sql.getSQLState() != null) {
        chain.append("[SQLState=").append(sql.getSQLState().replaceAll("[^A-Za-z0-9]", "")).append(']');
      }
      current = current.getCause();
    }
    return chain.length() == 0 ? "" : ", causes=" + chain;
  }

  private static boolean isProduction() {
    return "production".equalsIgnoreCase(System.getenv("APP_ENV"));
  }

  private static String safeOperation(String operation) {
    if (operation == null || operation.isBlank()) return "Application operation failed";
    return operation.replaceAll("[^A-Za-z0-9 _./:-]", "_");
  }
}
