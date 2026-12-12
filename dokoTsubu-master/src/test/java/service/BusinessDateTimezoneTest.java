package service;

import config.Database;
import dao.Sql;
import dao.UserDAO;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import model.User;
import util.AppClock;

/**
 * 回帰テスト: 業務日付は日本時間で判定し、DB の CURRENT_DATE (DB/JVM のタイムゾーン依存) に頼らないこと。
 * JVM を UTC にした状態で、日本時間の深夜 (UTC ではまだ前日) を再現して検査する。
 */
public class BusinessDateTimezoneTest {
  public static void main(String[] args) throws Exception {
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    System.setProperty("shiftapp.dataDir", Files.createTempDirectory("shiftflow-timezone-test-").toString());
    Database.initialize();
    UserDAO users = new UserDAO();
    User employee = users.authenticate("employee@example.com", "Password1!");
    User hr = users.authenticate("hr@example.com", "Password1!");
    PortalService portal = new PortalService();

    LocalDate businessDay = LocalDate.of(2030, 3, 10);
    AppClock.useFixed(businessDay);
    check(AppClock.today().equals(businessDay), "AppClock fixed");
    check(Database.todaySql().equals("DATE '2030-03-10'"), "SQL business date literal uses JST date");
    check(AppClock.startOfDayInDbTime(businessDay).equals(LocalDateTime.of(2030, 3, 9, 15, 0)),
        "JST midnight converted to DB time (UTC)");

    // ダッシュボード: 本日の出勤者数は日本時間の業務日付で数える
    Sql.update("INSERT INTO shifts(user_id,work_date,work_type_code,status,updated_by,updated_at) VALUES(?,?,'DAY','CONFIRMED',?,CURRENT_TIMESTAMP)",
        employee.getId(), businessDay, hr.getId());
    long workers = ((Number) portal.dashboard(hr).get("todayWorkers")).longValue();
    check(workers >= 1, "dashboard counts shifts on the JST business date (got " + workers + ")");
    AppClock.useFixed(businessDay.plusDays(1));
    long nextDayWorkers = ((Number) portal.dashboard(hr).get("todayWorkers")).longValue();
    check(nextDayWorkers == workers - 1, "dashboard follows the business date, not the database clock");
    AppClock.useFixed(businessDay);

    // 操作履歴の日付絞り込み: 日本時間 01:00 (UTC では前日 16:00) の記録は、日本時間の当日に含まれる
    LocalDateTime oneAmJst = AppClock.startOfDayInDbTime(businessDay).plusHours(1);
    Sql.insert("INSERT INTO audit_logs(action,target_type,target_id,created_at) VALUES('TZ_TEST','SYSTEM','1',?)", oneAmJst);
    List<Map<String, Object>> sameDay = portal.audit(hr, businessDay, businessDay, null, "TZ_TEST", null);
    check(sameDay.size() == 1, "audit filter includes 01:00 JST in the JST day");
    List<Map<String, Object>> previousDay = portal.audit(hr, businessDay.minusDays(1), businessDay.minusDays(1), null, "TZ_TEST", null);
    check(previousDay.isEmpty(), "audit filter excludes 01:00 JST from the previous JST day");

    AppClock.useSystem();
    check(ZoneId.of("Asia/Tokyo").equals(AppClock.ZONE), "business zone is Asia/Tokyo");
    System.out.println("BusinessDateTimezoneTest: all checks passed");
  }

  private static void check(boolean condition, String label) {
    if (!condition) throw new AssertionError("Failed: " + label);
  }
}
