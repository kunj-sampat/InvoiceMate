package com.invoicemate.repository;

import com.invoicemate.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByUserId(Long userId);
    List<Payment> findByInvoiceId(Long invoiceId);
    List<Payment> findByInvoiceIdIn(List<Long> invoiceIds);
    List<Payment> findByUserIdAndPaymentDateBetween(Long userId, LocalDate from, LocalDate to);
    
    @Query("SELECT COALESCE(SUM(p.amount), 0.0) FROM Payment p WHERE p.invoiceId = :invoiceId")
    double sumAmountByInvoiceId(@Param("invoiceId") Long invoiceId);

    @Query("SELECT COALESCE(SUM(p.amount), 0.0) FROM Payment p WHERE p.userId = :userId")
    double sumAmountByUserId(@Param("userId") Long userId);

    @Query("SELECT COALESCE(SUM(p.amount), 0.0) FROM Payment p WHERE p.userId = :userId AND p.paymentDate BETWEEN :from AND :to")
    double sumAmountByUserIdAndPaymentDateBetween(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
