package com.invoicemate.repository;

import com.invoicemate.model.InvoiceItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, Long> {
    List<InvoiceItem> findByInvoiceId(Long invoiceId);
    List<InvoiceItem> findByInvoiceIdIn(List<Long> invoiceIds);

    @Query("SELECT ii.productId, COALESCE(SUM(ii.quantity), 0) FROM InvoiceItem ii " +
           "WHERE ii.productId IS NOT NULL AND ii.invoiceId IN (" +
           "  SELECT i.id FROM Invoice i WHERE i.userId = :userId AND i.isEstimate = false " +
           "  AND i.status != 'DRAFT' AND i.invoiceDate >= :sinceDate" +
           ") GROUP BY ii.productId")
    List<Object[]> sumSoldQuantitiesSince(@Param("userId") Long userId, @Param("sinceDate") LocalDate sinceDate);

    @Modifying
    @Transactional
    void deleteByInvoiceId(Long invoiceId);
}
