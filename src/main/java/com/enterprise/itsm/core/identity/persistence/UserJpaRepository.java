package com.enterprise.itsm.core.identity.persistence;

import com.enterprise.itsm.core.identity.domain.User;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserJpaRepository extends JpaRepository<User, UUID> {
}
