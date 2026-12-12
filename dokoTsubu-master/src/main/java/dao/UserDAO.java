package dao;

import config.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import model.User;
import util.PasswordUtil;
import util.SecurityLog;

public class UserDAO {
  /** 存在しないユーザーでも同じコストの検証を行い、応答時間によるアカウント有無の推測を防ぐ。 */
  private static final String DUMMY_HASH = PasswordUtil.hash(java.util.UUID.randomUUID().toString());

  public enum PasswordChangeResult { CHANGED, WRONG_CURRENT_PASSWORD, TOO_SHORT }

  public User authenticate(String email, String password) {
    String sql = "SELECT u.*,b.name branch_name,d.name department_name FROM users u "
        + "JOIN branches b ON b.id=u.branch_id JOIN departments d ON d.id=u.department_id "
        + "WHERE LOWER(u.email)=LOWER(?) AND u.active=TRUE";
    try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
      p.setString(1, email == null ? "" : email.trim());
      User authenticated;
      String storedHash;
      try (ResultSet rs = p.executeQuery()) {
        if (!rs.next()) {
          PasswordUtil.verify(password == null ? "" : password, DUMMY_HASH);
          return null;
        }
        storedHash = rs.getString("password_hash");
        if (!PasswordUtil.verify(password, storedHash)) return null;
        authenticated = map(rs);
      }
      if (PasswordUtil.needsRehash(storedHash)) {
        try (PreparedStatement update = c.prepareStatement("UPDATE users SET password_hash=? WHERE id=?")) {
          update.setString(1, PasswordUtil.hash(password));
          update.setLong(2, authenticated.getId());
          update.executeUpdate();
        }
      }
      return authenticated;
    } catch (SQLException e) {
      SecurityLog.error("User authentication query failed", e);
      throw new IllegalStateException("Login failed", e);
    }
  }

  public User findById(long id) {
    return findById(id, false);
  }

  public User findActiveById(long id) {
    return findById(id, true);
  }

  private User findById(long id, boolean activeOnly) {
    String sql = "SELECT u.*,b.name branch_name,d.name department_name FROM users u "
        + "JOIN branches b ON b.id=u.branch_id JOIN departments d ON d.id=u.department_id WHERE u.id=?"
        + (activeOnly ? " AND u.active=TRUE" : "");
    try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
      p.setLong(1, id);
      try (ResultSet rs = p.executeQuery()) { return rs.next() ? map(rs) : null; }
    } catch (SQLException e) {
      SecurityLog.error("User lookup query failed", e);
      throw new IllegalStateException("Could not load user", e);
    }
  }

  public void updateLocale(long id, String locale) {
    if (!"en".equals(locale)) locale = "ja";
    try (Connection c = Database.getConnection();
         PreparedStatement p = c.prepareStatement("UPDATE users SET locale=? WHERE id=?")) {
      p.setString(1, locale); p.setLong(2, id); p.executeUpdate();
    } catch (SQLException e) {
      SecurityLog.error("User locale update failed", e);
      throw new IllegalStateException("Could not update locale", e);
    }
  }

  /** 現在のパスワードを確認したうえで変更する。成功時は credential_version を進め、既存セッションを無効化する。 */
  public PasswordChangeResult changePassword(long id, String currentPassword, String newPassword) {
    if (newPassword == null || newPassword.length() < 10) return PasswordChangeResult.TOO_SHORT;
    try (Connection c = Database.getConnection();
         PreparedStatement find = c.prepareStatement("SELECT password_hash FROM users WHERE id=? AND active=TRUE")) {
      find.setLong(1, id);
      String storedHash;
      try (ResultSet rs = find.executeQuery()) { storedHash = rs.next() ? rs.getString("password_hash") : DUMMY_HASH; }
      if (!PasswordUtil.verify(currentPassword, storedHash)) return PasswordChangeResult.WRONG_CURRENT_PASSWORD;
    } catch (SQLException e) {
      SecurityLog.error("User password verification failed", e);
      throw new IllegalStateException("Could not verify password", e);
    }
    updatePassword(id, newPassword);
    return PasswordChangeResult.CHANGED;
  }

  public void updatePassword(long id, String password) {
    try (Connection c = Database.getConnection();
         PreparedStatement p = c.prepareStatement("UPDATE users SET password_hash=?,credential_version=credential_version+1 WHERE id=?")) {
      p.setString(1, PasswordUtil.hash(password)); p.setLong(2, id); p.executeUpdate();
    } catch (SQLException e) {
      SecurityLog.error("User password update failed", e);
      throw new IllegalStateException("Could not update password", e);
    }
  }

  private User map(ResultSet rs) throws SQLException {
    User user = new User(rs.getLong("id"), rs.getString("employee_number"), rs.getString("name"),
        rs.getString("email"), rs.getString("role"), rs.getLong("branch_id"),
        rs.getLong("department_id"), rs.getString("branch_name"),
        rs.getString("department_name"), rs.getString("locale"));
    user.setCredentialVersion(rs.getInt("credential_version"));
    return user;
  }
}
