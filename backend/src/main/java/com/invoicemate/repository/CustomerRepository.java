package com.invoicemate.repository;

import com.invoicemate.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    List<Customer> findByUserId(Long userId);
    List<Customer> findByUserIdAndNameContainingIgnoreCase(Long userId, String name);

    @Query("SELECT c FROM Customer c WHERE c.userId = :userId AND (" +
           ":search = '' OR LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "OR LOWER(COALESCE(c.email, '')) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           "ORDER BY c.createdAt DESC, c.id DESC")
    Page<Customer> findPagedFiltered(@Param("userId") Long userId, @Param("search") String search, Pageable pageable);

    long countByUserId(Long userId);
    java.util.Optional<Customer> findByIdAndUserId(Long id, Long userId);
}
