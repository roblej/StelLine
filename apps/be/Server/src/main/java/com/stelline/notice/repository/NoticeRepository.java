package com.stelline.notice.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.stelline.notice.domain.Notice;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    Optional<Notice> findBySourceCafeIdAndSourceArticleId(long sourceCafeId, long sourceArticleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Notice> findLockedBySourceCafeIdAndSourceArticleId(long sourceCafeId, long sourceArticleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Notice> findLockedById(long id);

    List<Notice> findAllBySourceCafeId(long sourceCafeId);
}
