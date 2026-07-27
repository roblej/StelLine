package com.stelline.notice.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.stelline.notice.domain.Notice;

public interface NoticeRepository extends JpaRepository<Notice, Long> {
}
