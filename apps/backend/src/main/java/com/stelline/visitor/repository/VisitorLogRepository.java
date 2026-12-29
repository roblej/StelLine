package com.stelline.visitor.repository;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.stelline.visitor.domain.VisitorLog;

public interface VisitorLogRepository extends JpaRepository<VisitorLog, Long> {

    long countByVisitDateAndBotFalse(LocalDate visitDate);

    long countByVisitDateAndBotTrue(LocalDate visitDate);

    @Query("SELECT COUNT(DISTINCT v.visitorHash) FROM VisitorLog v "
            + "WHERE v.visitDate = :visitDate AND v.bot = false")
    long countDistinctVisitorsByVisitDateAndBotFalse(
            @Param("visitDate") LocalDate visitDate
    );

    @Modifying
    @Query("DELETE FROM VisitorLog v WHERE v.visitDate < :cutoffDate")
    int deleteOlderThan(@Param("cutoffDate") LocalDate cutoffDate);
}
