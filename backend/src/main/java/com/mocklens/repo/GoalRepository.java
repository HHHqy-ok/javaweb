package com.mocklens.repo;

import com.mocklens.domain.GoalEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GoalRepository extends JpaRepository<GoalEntity, Long> {

    List<GoalEntity> findByOwnerIdOrderByCreatedAtDesc(String ownerId);

    Optional<GoalEntity> findByOwnerIdAndPositionId(String ownerId, String positionId);

    List<GoalEntity> findAllByOrderByCreatedAtDesc();

    /** 按归属批量删除（账号注销级联清理）。 */
    void deleteByOwnerId(String ownerId);
}
