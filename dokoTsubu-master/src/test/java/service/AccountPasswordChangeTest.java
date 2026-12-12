package service;

import config.Database;
import dao.UserDAO;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import model.User;

/**
 * 回帰テスト(フェーズ2):
 * - /account のパスワード変更に現在のパスワードを必須化
 * - パスワード変更(本人変更・再設定トークン)で既存セッションを無効化
 * - 存在しないメールアドレスでもパスワード検証コストをかけ、応答時間でアカウント有無を推測させない
 */
public class AccountPasswordChangeTest {
  public static void main(String[] args) throws Exception {
    System.setProperty("shiftapp.dataDir", Files.createTempDirectory("shiftflow-password-change-test-").toString());
    Database.initialize();
    UserDAO users = new UserDAO();
    SessionUserService sessions = new SessionUserService();

    User hr = users.authenticate("hr@example.com", "Password1!");
    check(hr != null, "initial HR can log in");
    int initialVersion = hr.getCredentialVersion();
    check(sessions.refresh(hr) != null, "fresh session is accepted");

    check(users.changePassword(hr.getId(), "wrong-password", "NewPassword123!") == UserDAO.PasswordChangeResult.WRONG_CURRENT_PASSWORD,
        "wrong current password rejected");
    check(users.changePassword(hr.getId(), null, "NewPassword123!") == UserDAO.PasswordChangeResult.WRONG_CURRENT_PASSWORD,
        "missing current password rejected");
    check(users.changePassword(hr.getId(), "Password1!", "short") == UserDAO.PasswordChangeResult.TOO_SHORT,
        "short new password rejected");
    check(users.authenticate("hr@example.com", "Password1!") != null, "rejected changes keep old password");
    check(sessions.refresh(hr) != null, "rejected changes keep session valid");

    check(users.changePassword(hr.getId(), "Password1!", "NewPassword123!") == UserDAO.PasswordChangeResult.CHANGED,
        "correct current password allows change");
    check(users.authenticate("hr@example.com", "Password1!") == null, "old password no longer works");
    User afterChange = users.authenticate("hr@example.com", "NewPassword123!");
    check(afterChange != null && afterChange.getCredentialVersion() == initialVersion + 1, "credential version incremented");
    check(sessions.refresh(hr) == null, "session created before password change is invalidated");
    check(sessions.refresh(afterChange) != null, "session with current credentials is accepted");

    AccountTokenService tokens = new AccountTokenService();
    String token = tokens.issue("hr@example.com", "RESET", "http://localhost");
    check(tokens.consume(token, "RESET", "ResetPassword123!"), "reset token consumed");
    check(sessions.refresh(afterChange) == null, "password reset invalidates existing sessions");
    User afterReset = users.authenticate("hr@example.com", "ResetPassword123!");
    check(afterReset != null && afterReset.getCredentialVersion() == initialVersion + 2, "reset increments credential version");

    users.updateLocale(afterReset.getId(), "en");
    check(sessions.refresh(afterReset) != null, "locale change does not invalidate session");

    long known = medianNanos(() -> users.authenticate("hr@example.com", "definitely-wrong"));
    long unknown = medianNanos(() -> users.authenticate("nobody-" + System.nanoTime() + "@example.com", "definitely-wrong"));
    check(unknown * 3 >= known, "unknown email still pays password hashing cost (known=" + known / 1_000_000
        + "ms unknown=" + unknown / 1_000_000 + "ms)");

    String authServlet = Files.readString(Path.of("src/main/java/servlet/AccountServlet.java"), StandardCharsets.UTF_8);
    check(authServlet.contains("users.changePassword(") && authServlet.contains("req.changeSessionId()"),
        "account update verifies current password and rotates session id");
    check(!authServlet.contains("users.updatePassword("), "account update no longer bypasses current password check");
    String appJsp = Files.readString(Path.of("src/main/webapp/WEB-INF/jsp/app.jsp"), StandardCharsets.UTF_8);
    check(appJsp.contains("name=\"currentPassword\""), "account form asks for current password");

    System.out.println("AccountPasswordChangeTest: all checks passed");
  }

  private static long medianNanos(Runnable action) {
    long[] samples = new long[5];
    for (int i = 0; i < samples.length; i++) {
      long start = System.nanoTime();
      action.run();
      samples[i] = System.nanoTime() - start;
    }
    java.util.Arrays.sort(samples);
    return samples[samples.length / 2];
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
