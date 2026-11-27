package com.invoicemate.repository;

import com.invoicemate.model.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    List<StockMovement> findByProductIdAndUserIdOrderByCreatedAtDesc(Long productId, Long userId);

    List<StockMovement> findByUserIdOrderByCreatedAtDesc(Long userId);
}
