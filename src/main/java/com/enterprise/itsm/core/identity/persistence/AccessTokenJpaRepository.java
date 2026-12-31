package com.enterprise.itsm.core.identity.persistence;

import com.enterprise.itsm.core.identity.domain.AccessToken;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccessTokenJpaRepository extends JpaRepository<AccessToken, UUID> {
}
