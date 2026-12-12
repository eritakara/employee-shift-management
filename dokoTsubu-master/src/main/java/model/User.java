package model;
import java.io.Serializable;

public class User implements Serializable {
  private static final long serialVersionUID = 1L;

  private long id;
  private String employeeNumber;
  private String name;
  private String email;

  private String role;
  private long branchId;
  private long departmentId;
  private String branchName;
  private String departmentName;
  private String locale;
  private int credentialVersion;

  public User() { }

  public User(long id, String employeeNumber, String name, String email, String role,
      long branchId, long departmentId, String branchName, String departmentName, String locale) {
    this.id = id;
    this.employeeNumber = employeeNumber;
    this.name = name;
    this.email = email;
    this.role = role;
    this.branchId = branchId;
    this.departmentId = departmentId;
    this.branchName = branchName;
    this.departmentName = departmentName;
    this.locale = locale;
  }
  public long getId() { return id; }
  public String getEmployeeNumber() { return employeeNumber; }
  public String getName() { return name; }
  public String getEmail() { return email; }

  public String getRole() { return role; }
  public long getBranchId() { return branchId; }
  public long getDepartmentId() { return departmentId; }
  public String getBranchName() { return branchName; }
  public String getDepartmentName() { return departmentName; }
  public String getLocale() { return locale; }
  /** パスワード変更ごとに増える値。セッション保持時の値と DB の値が異なれば、そのセッションは無効。 */
  public int getCredentialVersion() { return credentialVersion; }
  public void setCredentialVersion(int credentialVersion) { this.credentialVersion = credentialVersion; }
  public boolean isHr() { return "HR".equals(role); }
  public boolean isManager() { return "MANAGER".equals(role); }
}
