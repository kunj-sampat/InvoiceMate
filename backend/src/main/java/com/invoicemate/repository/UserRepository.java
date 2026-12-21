package com.invoicemate.repository;

import com.invoicemate.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findFirstByLogoPath(String logoPath);
    Optional<User> findFirstBySignaturePath(String signaturePath);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);

    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.role = 'USER' WHERE u.role IS NULL OR u.role = ''")
    int backfillMissingRoles();

    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.welcomeEmailSent = true WHERE u.welcomeEmailSent IS NULL OR u.welcomeEmailSent = false")
    int backfillWelcomeEmailSent();
}
