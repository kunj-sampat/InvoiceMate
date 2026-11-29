package com.invoicemate.repository;

import com.invoicemate.model.Invoice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    List<Invoice> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<Invoice> findByUserIdAndStatus(Long userId, String status);
    List<Invoice> findByUserIdAndCustomerId(Long userId, Long customerId);
    List<Invoice> findByUserIdAndInvoiceDateBetween(Long userId, LocalDate from, LocalDate to);
    List<Invoice> findByUserIdAndIsEstimateOrderByCreatedAtDesc(Long userId, boolean isEstimate);
    
    @Query("SELECT i FROM Invoice i WHERE i.userId = :userId AND (i.invoiceNumber LIKE %:query% OR i.customerId IN (SELECT c.id FROM Customer c WHERE c.name LIKE %:query%))")
    List<Invoice> searchInvoices(@Param("userId") Long userId, @Param("query") String query);

    @Query("SELECT i FROM Invoice i WHERE i.userId = :userId AND i.isEstimate = :isEstimate " +
           "AND (:status = '' OR UPPER(REPLACE(COALESCE(i.status, ''), ' ', '_')) = :status) " +
           "AND i.invoiceDate >= :fromDate AND i.invoiceDate <= :toDate " +
           "AND (:search = '' OR LOWER(i.invoiceNumber) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "     OR i.customerId IN (SELECT c.id FROM Customer c WHERE c.userId = :userId AND LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%')))) " +
           "ORDER BY i.createdAt DESC, i.id DESC")
    Page<Invoice> findPagedFiltered(
            @Param("userId") Long userId,
            @Param("isEstimate") boolean isEstimate,
            @Param("status") String status,
            @Param("search") String search,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable
    );

    @Modifying
    @Transactional
    @Query("UPDATE Invoice i SET i.isEstimate = true WHERE i.isEstimate = false AND UPPER(i.invoiceNumber) LIKE 'EST-%'")
    int repairMisclassifiedEstimates();
    
    long countByUserId(Long userId);
    long countByUserIdAndIsEstimateFalse(Long userId);
    long countByUserIdAndStatus(Long userId, String status);
    long countByUserIdAndStatusAndIsEstimateFalse(Long userId, String status);
    
    @Query("SELECT COALESCE(SUM(CASE WHEN i.grandTotal - COALESCE(i.creditedAmount, 0) > 0 THEN i.grandTotal - COALESCE(i.creditedAmount, 0) ELSE 0 END), 0) FROM Invoice i WHERE i.userId = :userId AND i.status != 'DRAFT' AND i.isEstimate = false")
    double sumGrandTotalByUserId(@Param("userId") Long userId);
    
    @Query("SELECT COALESCE(SUM(i.amountPaid), 0) FROM Invoice i WHERE i.userId = :userId AND i.status != 'DRAFT' AND i.isEstimate = false")
    double sumAmountPaidByUserId(@Param("userId") Long userId);
    
    List<Invoice> findByUserIdAndStatusAndDueDateBefore(Long userId, String status, LocalDate date);
    List<Invoice> findTop10ByUserIdOrderByCreatedAtDesc(Long userId);
    List<Invoice> findTop10ByUserIdAndIsEstimateFalseOrderByCreatedAtDesc(Long userId);
    List<Invoice> findByCustomerIdAndUserIdAndIsEstimateFalseAndInvoiceDateBetween(
        Long customerId, Long userId, java.time.LocalDate from, java.time.LocalDate to
    );

    java.util.Optional<Invoice> findByShareToken(String shareToken);
    List<Invoice> findByShareTokenIsNullOrShareToken(String shareToken);
}
