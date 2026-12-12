package util;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * 業務日付 (日本時間) の取得元。本番ではシステム時計を使い、テストでは {@link #useFixed(LocalDate)} で日付を固定できる。
 * これにより「固定日付のテストが、実際の日付が過ぎると失敗する」問題を防ぐ。
 */
public final class AppClock {
  public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");
  private static volatile Clock clock = Clock.system(ZONE);

  private AppClock() { }

  public static LocalDate today() { return LocalDate.now(clock); }
  public static LocalDateTime now() { return LocalDateTime.now(clock); }
  public static YearMonth currentMonth() { return YearMonth.now(clock); }

  /**
   * 日本時間の指定日の 0:00 を、DB に保存される時刻 (CURRENT_TIMESTAMP の基準 = JVM のタイムゾーン) に変換する。
   * created_at などの時刻列を「日本時間の 1 日」で絞り込むときに使う。
   */
  public static LocalDateTime startOfDayInDbTime(LocalDate date) {
    return date.atStartOfDay(ZONE).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
  }

  /** テスト用: 指定日の正午 (日本時間) に固定する。 */
  public static void useFixed(LocalDate date) {
    clock = Clock.fixed(date.atTime(12, 0).atZone(ZONE).toInstant(), ZONE);
  }

  /** テスト用: システム時計に戻す。 */
  public static void useSystem() {
    clock = Clock.system(ZONE);
  }
}
