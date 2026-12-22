package com.mocklens.repo;

import com.mocklens.domain.FeedbackEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FeedbackRepository extends JpaRepository<FeedbackEntity, Long> {

    List<FeedbackEntity> findTop50ByOrderByCreatedAtDesc();

    List<FeedbackEntity> findByOwnerIdOrderByCreatedAtDesc(String ownerId);
}
