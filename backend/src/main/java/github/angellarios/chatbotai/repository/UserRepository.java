package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserEntity, Long> {

    Optional<UserEntity> findByEmail(String email);

    boolean existsByRole(UserRole role);

    /** Keyset page ordered by email (unique): users after the cursor, or the first page when it is null. */
    @Query("select u from UserEntity u where :after is null or u.email > :after order by u.email")
    List<UserEntity> findPage(@Param("after") String after, Limit limit);

    /**
     * Locks every active superadmin until the transaction ends, so two concurrent changes cannot each
     * leave "one more superadmin" behind (RN-53).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where u.role = github.angellarios.chatbotai.model.UserRole.SUPERADMIN and u.active = true order by u.id")
    List<UserEntity> lockActiveSuperadmins();

    /**
     * RN-50: counts one more failed attempt and locks the account when the limit is reached, in one atomic
     * statement. A lock that already expired starts the count again from 1.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            update app_user
               set failed_login_attempts = case when locked_until is not null and locked_until <= :now
                                                then 1 else failed_login_attempts + 1 end,
                   locked_until = case when (case when locked_until is not null and locked_until <= :now
                                                  then 1 else failed_login_attempts + 1 end) >= :maxAttempts
                                       then :lockUntil
                                       when locked_until is not null and locked_until <= :now then null
                                       else locked_until end
             where user_id = :id
            """, nativeQuery = true)
    int recordFailedLogin(@Param("id") Long id, @Param("now") Instant now,
                          @Param("maxAttempts") int maxAttempts, @Param("lockUntil") Instant lockUntil);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserEntity u set u.failedLoginAttempts = 0, u.lockedUntil = null, u.lastLoginAt = :now where u.id = :id")
    int recordSuccessfulLogin(@Param("id") Long id, @Param("now") Instant now);
}
