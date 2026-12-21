package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.ServiceMinutesLedger;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Mapper
public interface ServiceMinutesLedgerMapper extends BaseMapper<ServiceMinutesLedger> {
    @Select("SELECT * FROM service_minutes_ledger WHERE biz_key = #{bizKey} LIMIT 1")
    ServiceMinutesLedger selectByBizKey(@Param("bizKey") String bizKey);

    @Select("SELECT * FROM service_minutes_ledger WHERE attendance_id = #{attendanceId} ORDER BY id ASC")
    List<ServiceMinutesLedger> listByAttendanceId(@Param("attendanceId") Long attendanceId);

    @Select("SELECT * FROM service_minutes_ledger WHERE volunteer_id = #{volunteerId} AND service_date BETWEEN #{from} AND #{to} ORDER BY service_date ASC, id ASC")
    List<ServiceMinutesLedger> listForPeriod(@Param("volunteerId") Long volunteerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Select("SELECT COALESCE(SUM(minutes_delta), 0) FROM service_minutes_ledger WHERE volunteer_id = #{volunteerId}")
    long sumByVolunteer(@Param("volunteerId") Long volunteerId);

    @Select("SELECT COALESCE(SUM(minutes_delta), 0) FROM service_minutes_ledger WHERE volunteer_id = #{volunteerId} AND service_date BETWEEN #{from} AND #{to}")
    long sumByVolunteerPeriod(@Param("volunteerId") Long volunteerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Select("SELECT COALESCE(SUM(minutes_delta), 0) FROM service_minutes_ledger WHERE service_record_id = #{serviceRecordId}")
    long sumByServiceRecord(@Param("serviceRecordId") Long serviceRecordId);

    @Select("SELECT DATE_FORMAT(service_date, '%Y-%m') AS month, SUM(minutes_delta) AS minutes FROM service_minutes_ledger WHERE volunteer_id = #{volunteerId} GROUP BY DATE_FORMAT(service_date, '%Y-%m') ORDER BY month DESC")
    List<Map<String, Object>> monthly(@Param("volunteerId") Long volunteerId);

    @Select("""
            SELECT sr.activity_id AS activityId, MAX(sr.activity_title_snapshot) AS title, SUM(l.minutes_delta) AS minutes
            FROM service_minutes_ledger l JOIN service_record sr ON sr.id = l.service_record_id
            WHERE l.volunteer_id = #{volunteerId}
            GROUP BY sr.activity_id HAVING SUM(l.minutes_delta) <> 0 ORDER BY minutes DESC
            """)
    List<Map<String, Object>> byActivity(@Param("volunteerId") Long volunteerId);

    @Select("""
            SELECT p.id AS volunteerId, p.total_minutes AS cachedMinutes, COALESCE((SELECT SUM(l.minutes_delta) FROM service_minutes_ledger l WHERE l.volunteer_id = p.id), 0) AS ledgerMinutes
            FROM volunteer_profile p
            WHERE p.total_minutes <> COALESCE((SELECT SUM(l.minutes_delta) FROM service_minutes_ledger l WHERE l.volunteer_id = p.id), 0)
            """)
    List<Map<String, Object>> findProfileMismatches();

    @Select("""
            SELECT sr.id AS serviceRecordId, sr.effective_minutes AS recordMinutes, COALESCE(SUM(l.minutes_delta), 0) AS ledgerMinutes
            FROM service_record sr LEFT JOIN service_minutes_ledger l ON l.service_record_id = sr.id
            GROUP BY sr.id, sr.effective_minutes
            HAVING sr.effective_minutes <> COALESCE(SUM(l.minutes_delta), 0)
            """)
    List<Map<String, Object>> findServiceRecordMismatches();
}
