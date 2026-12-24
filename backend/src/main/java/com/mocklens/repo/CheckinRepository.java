package com.mocklens.repo;

import com.mocklens.domain.CheckinEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CheckinRepository extends JpaRepository<CheckinEntity, Long> {

    List<CheckinEntity> findTop60ByOwnerIdOrderByDayDesc(String ownerId);

    Optional<CheckinEntity> findByOwnerIdAndDay(String ownerId, String day);

    /** 按归属批量删除（账号注销级联清理）。 */
    void deleteByOwnerId(String ownerId);
}
