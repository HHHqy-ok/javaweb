package com.mocklens.repo;

import com.mocklens.domain.MistakeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MistakeRepository extends JpaRepository<MistakeEntity, Long> {

    List<MistakeEntity> findByOwnerIdOrderByUpdatedAtDesc(String ownerId);

    Optional<MistakeEntity> findByOwnerIdAndQid(String ownerId, String qid);
}
