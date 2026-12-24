package com.mocklens.repo;

import com.mocklens.domain.NoteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NoteRepository extends JpaRepository<NoteEntity, Long> {

    List<NoteEntity> findByOwnerIdOrderByCreatedAtDesc(String ownerId);

    /** 按归属批量删除（账号注销级联清理）。 */
    void deleteByOwnerId(String ownerId);
}
