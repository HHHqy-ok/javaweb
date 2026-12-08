package com.mocklens.repo;

import com.mocklens.domain.AuthTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AuthTokenRepository extends JpaRepository<AuthTokenEntity, String> {

    Optional<AuthTokenEntity> findByToken(String token);

    void deleteByToken(String token);

    void deleteByUserId(String userId);

    void deleteByExpiresAtLessThan(long time);
}
