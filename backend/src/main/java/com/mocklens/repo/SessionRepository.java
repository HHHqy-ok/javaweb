package com.mocklens.repo;

import com.mocklens.domain.SessionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SessionRepository extends JpaRepository<SessionEntity, String> {

    List<SessionEntity> findTop50ByStatusOrderByStartedAtDesc(String status);

    /** 训练档案只取本人的已结束记录，别人的记录一律不出现。 */
    List<SessionEntity> findTop50ByOwnerIdAndStatusOrderByStartedAtDesc(String ownerId, String status);

    /** 分页查询：档案列表用。 */
    Page<SessionEntity> findByOwnerIdAndStatus(String ownerId, String status, Pageable pageable);

    /** 全量（倒序）：统计与成长曲线用。 */
    List<SessionEntity> findByOwnerIdAndStatusOrderByStartedAtDesc(String ownerId, String status);

    List<SessionEntity> findAllByOrderByStartedAtDesc();

    /** 升级到多用户之前遗留的记录（没有归属）。 */
    List<SessionEntity> findByOwnerIdIsNull();
}
