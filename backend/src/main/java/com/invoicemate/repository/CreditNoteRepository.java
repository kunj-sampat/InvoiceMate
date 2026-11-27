package com.invoicemate.repository;

import com.invoicemate.model.CreditNote;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CreditNoteRepository extends JpaRepository<CreditNote, Long> {
    List<CreditNote> findByInvoiceIdOrderByCreatedAtDesc(Long invoiceId);
    Optional<CreditNote> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT cn FROM CreditNote cn WHERE cn.userId = :userId AND " +
           "(:search = '' OR LOWER(cn.creditNoteNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
           " OR LOWER(cn.reason) LIKE LOWER(CONCAT('%', :search, '%')) " +
           " OR cn.invoiceId IN (SELECT i.id FROM Invoice i WHERE i.userId = :userId AND LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           " OR cn.customerId IN (SELECT c.id FROM Customer c WHERE c.userId = :userId AND LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%')))) AND " +
           "cn.issueDate >= :from AND cn.issueDate <= :to " +
           "ORDER BY cn.createdAt DESC, cn.id DESC")
    Page<CreditNote> searchCreditNotes(
            @Param("userId") Long userId,
            @Param("search") String search,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable pageable
    );
}
