package com.invoicemate.repository;

import com.invoicemate.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findByUserId(Long userId);
    List<Product> findByUserIdAndNameContainingIgnoreCase(Long userId, String name);

    @Query("SELECT p FROM Product p WHERE p.userId = :userId " +
           "AND (:search = '' OR LOWER(p.name) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "     OR LOWER(COALESCE(p.sku, '')) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "     OR LOWER(COALESCE(p.description, '')) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           "AND (:category = 'ALL' OR UPPER(COALESCE(p.category, 'PRODUCT')) = :category) " +
           "AND (:stockFilter = 'ALL' " +
           "     OR (:stockFilter = 'OUT_OF_STOCK' AND p.trackInventory = true AND UPPER(COALESCE(p.category, 'PRODUCT')) != 'SERVICE' AND p.stockQuantity <= 0) " +
           "     OR (:stockFilter = 'LOW_STOCK' AND p.trackInventory = true AND UPPER(COALESCE(p.category, 'PRODUCT')) != 'SERVICE' AND p.stockQuantity > 0 AND p.stockQuantity <= p.lowStockThreshold) " +
           "     OR (:stockFilter = 'IN_STOCK' AND p.trackInventory = true AND UPPER(COALESCE(p.category, 'PRODUCT')) != 'SERVICE' AND p.stockQuantity > p.lowStockThreshold)) " +
           "ORDER BY p.id DESC")
    Page<Product> findPagedFiltered(
            @Param("userId") Long userId,
            @Param("search") String search,
            @Param("category") String category,
            @Param("stockFilter") String stockFilter,
            Pageable pageable
    );
}
