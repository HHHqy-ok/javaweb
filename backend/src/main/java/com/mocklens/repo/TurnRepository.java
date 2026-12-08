package com.mocklens.repo;

import com.mocklens.domain.TurnEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TurnRepository extends JpaRepository<TurnEntity, Long> {

    List<TurnEntity> findBySessionIdOrderByIdAsc(String sessionId);

    void deleteBySessionId(String sessionId);
}
