package com.mocklens.repo;

import com.mocklens.domain.LoopholeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LoopholeRepository extends JpaRepository<LoopholeEntity, Long> {

    List<LoopholeEntity> findByOwnerIdOrderByFoundAtDesc(String ownerId);

    Optional<LoopholeEntity> findByOwnerIdAndTag(String ownerId, String tag);

    /** 按归属批量删除（账号注销级联清理）。 */
    void deleteByOwnerId(String ownerId);
}
