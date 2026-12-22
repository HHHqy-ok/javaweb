package com.mocklens.repo;

import com.mocklens.domain.AuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditRepository extends JpaRepository<AuditEntity, Long> {

    List<AuditEntity> findTop100ByOrderByCreatedAtDesc();
}
