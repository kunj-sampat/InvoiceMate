package com.invoicemate.service;

import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.dto.ProductRequest;
import com.invoicemate.dto.StockMovementDto;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.Product;
import com.invoicemate.model.StockMovement;
import com.invoicemate.repository.ProductRepository;
import com.invoicemate.repository.StockMovementRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.stream.Collectors;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final ForexService forexService;

    public ProductService(ProductRepository productRepository,
                          StockMovementRepository stockMovementRepository) {
        this(productRepository, stockMovementRepository, null);
    }

    @Autowired
    public ProductService(ProductRepository productRepository,
                          StockMovementRepository stockMovementRepository,
                          @Autowired(required = false) ForexService forexService) {
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.forexService = forexService;
    }

    public List<Product> getProducts(Long userId) {
        return productRepository.findByUserId(userId);
    }

    public Product getProduct(Long userId, Long productId) {
        Product p = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        if (!p.getUserId().equals(userId)) throw new UnauthorizedException("Not your product");
        return p;
    }

    public List<Product> searchProducts(Long userId, String query) {
        return productRepository.findByUserIdAndNameContainingIgnoreCase(userId, query);
    }

    public PagedResponse<Product> getProductsPaged(Long userId, String search, String category, String stockFilter, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String q = search != null ? search.trim() : "";
        String cat = (category != null && !category.isBlank()) ? category.trim().toUpperCase() : "ALL";
        String sf = (stockFilter != null && !stockFilter.isBlank()) ? stockFilter.trim().toUpperCase() : "ALL";

        Page<Product> paged = productRepository.findPagedFiltered(
                userId, q, cat, sf, PageRequest.of(safePage, safeSize));

        // Compute global catalog summary across all user items
        List<Product> all = productRepository.findByUserId(userId);
        int totalItems = all.size();
        int prodCount = 0;
        int servCount = 0;
        long totalUnits = 0;
        int lowStockCount = 0;
        double totalStockValue = 0.0;
        for (Product p : all) {
            boolean isService = "SERVICE".equalsIgnoreCase(p.getCategory()) || !p.isTrackInventory();
            if (isService) {
                servCount++;
            } else {
                prodCount++;
                totalUnits += p.getStockQuantity();
                double unitCost = (p.getCostPrice() != null && p.getCostPrice() > 0) ? p.getCostPrice() : p.getPrice();
                totalStockValue += p.toInr(p.getStockQuantity() * unitCost);
                if (p.getStockQuantity() <= p.getLowStockThreshold()) {
                    lowStockCount++;
                }
            }
        }
        Map<String, Object> summary = new java.util.LinkedHashMap<>();
        summary.put("totalItems", totalItems);
        summary.put("prodCount", prodCount);
        summary.put("servCount", servCount);
        summary.put("totalUnits", totalUnits);
        summary.put("lowStockCount", lowStockCount);
        summary.put("totalStockValue", totalStockValue);

        return PagedResponse.of(paged, paged.getContent(), summary);
    }

    @Transactional
    public List<Product> bulkUpsertProducts(Long userId, List<ProductRequest> requests) {
        List<Product> existing = productRepository.findByUserId(userId);
        Map<String, Product> skuMap = new HashMap<>();
        for (Product p : existing) {
            if (p.getSku() != null && !p.getSku().trim().isEmpty()) {
                skuMap.put(p.getSku().trim().toLowerCase(), p);
            }
        }

        List<Product> toSave = new ArrayList<>();
        for (ProductRequest req : requests) {
            if (req.getName() == null || req.getName().trim().isEmpty()) continue;
            Product p;
            String reqSku = req.getSku() != null ? req.getSku().trim().toLowerCase() : null;
            if (reqSku != null && skuMap.containsKey(reqSku)) {
                p = skuMap.get(reqSku);
            } else {
                p = new Product();
                p.setUserId(userId);
            }
            applyFields(p, req);
            toSave.add(p);
        }
        return productRepository.saveAll(toSave);
    }

    @Transactional
    public Product createProduct(Long userId, ProductRequest req) {
        Product p = new Product();
        p.setUserId(userId);
        applyFields(p, req);
        Product saved = productRepository.save(p);
        // Log initial stock if non-zero
        if (saved.getStockQuantity() > 0) {
            logMovement(saved.getId(), userId, saved.getStockQuantity(), 0, saved.getStockQuantity(),
                    "INITIAL_STOCK", null, "Initial stock on product creation");
        }
        return saved;
    }

    @Transactional
    public Product updateProduct(Long userId, Long productId, ProductRequest req) {
        Product p = getProduct(userId, productId);
        int prevQty = p.getStockQuantity();
        applyFields(p, req);
        Product saved = productRepository.save(p);
        int newQty = saved.getStockQuantity();
        if (newQty != prevQty) {
            logMovement(productId, userId, newQty - prevQty, prevQty, newQty,
                    "ADJUSTMENT", null, "Manual stock adjustment via product edit");
        }
        return saved;
    }

    @Transactional
    public Product adjustStock(Long userId, Long productId, int delta, String reason, String reference, String note) {
        Product p = getProduct(userId, productId);
        int before = p.getStockQuantity();
        int after = Math.max(0, before + delta);
        p.setStockQuantity(after);
        Product saved = productRepository.save(p);
        logMovement(productId, userId, after - before, before, after,
                reason != null ? reason : (delta >= 0 ? "MANUAL_RESTOCK" : "ADJUSTMENT"),
                reference, note);
        return saved;
    }

    // Legacy overload for backward compat (called with just delta)
    @Transactional
    public Product adjustStock(Long userId, Long productId, int delta) {
        return adjustStock(userId, productId, delta, delta >= 0 ? "QUICK_INCREMENT" : "ADJUSTMENT", null, null);
    }

    public List<StockMovementDto> getMovements(Long userId, Long productId) {
        List<StockMovement> movements = productId != null
                ? stockMovementRepository.findByProductIdAndUserIdOrderByCreatedAtDesc(productId, userId)
                : stockMovementRepository.findByUserIdOrderByCreatedAtDesc(userId);

        // Build a product name/sku lookup
        Map<Long, Product> productMap = productRepository.findByUserId(userId)
                .stream().collect(Collectors.toMap(Product::getId, p -> p));

        return movements.stream().map(m -> {
            StockMovementDto dto = new StockMovementDto();
            dto.setId(m.getId());
            dto.setProductId(m.getProductId());
            Product prod = productMap.get(m.getProductId());
            if (prod != null) {
                dto.setProductName(prod.getName());
                dto.setProductSku(prod.getSku());
            }
            dto.setDelta(m.getDelta());
            dto.setQuantityBefore(m.getQuantityBefore());
            dto.setQuantityAfter(m.getQuantityAfter());
            dto.setReason(m.getReason());
            dto.setReference(m.getReference());
            dto.setNote(m.getNote());
            dto.setCreatedAt(m.getCreatedAt());
            return dto;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void deleteProduct(Long userId, Long productId) {
        Product p = getProduct(userId, productId);
        productRepository.delete(p);
    }

    private void logMovement(Long productId, Long userId, int delta, int before, int after,
                              String reason, String reference, String note) {
        StockMovement sm = new StockMovement();
        sm.setProductId(productId);
        sm.setUserId(userId);
        sm.setDelta(delta);
        sm.setQuantityBefore(before);
        sm.setQuantityAfter(after);
        sm.setReason(reason);
        sm.setReference(reference);
        sm.setNote(note);
        stockMovementRepository.save(sm);
    }

    private void applyFields(Product p, ProductRequest req) {
        p.setName(req.getName());
        p.setSku(req.getSku());
        String cat = (req.getCategory() != null && !req.getCategory().isEmpty()) ? req.getCategory().toUpperCase() : "PRODUCT";
        p.setCategory(cat);
        p.setUnit((req.getUnit() != null && !req.getUnit().isEmpty()) ? req.getUnit() : ("SERVICE".equals(cat) ? "hrs" : "pcs"));
        p.setDescription(req.getDescription());
        p.setHsnSacCode(req.getHsnSacCode());
        p.setDefaultGstPercent(req.getDefaultGstPercent() > 0 ? req.getDefaultGstPercent() : 18.0);
        p.setPrice(req.getPrice());
        p.setCostPrice(req.getCostPrice() != null && req.getCostPrice() > 0 ? req.getCostPrice() : null);
        String curr = CurrencyUtil.normalizeCurrency(req.getCurrency());
        p.setCurrency(curr);
        if ("INR".equals(curr)) {
            p.setExchangeRate(1.0);
        } else if (req.getExchangeRate() != null && req.getExchangeRate() > 0) {
            p.setExchangeRate(CurrencyUtil.roundRate(req.getExchangeRate()));
        } else if (forexService != null) {
            try {
                ForexService.ForexQuote q = forexService.fetchRateToInr(curr, LocalDate.now());
                p.setExchangeRate(q != null && q.rate() > 0 ? CurrencyUtil.roundRate(q.rate()) : 1.0);
            } catch (Exception ignored) {
                p.setExchangeRate(1.0);
            }
        } else {
            p.setExchangeRate(1.0);
        }
        boolean track = !"SERVICE".equals(cat) && (req.getTrackInventory() == null || req.getTrackInventory());
        p.setTrackInventory(track);
        p.setStockQuantity(req.getStockQuantity() != null ? Math.max(0, req.getStockQuantity()) : 0);
        p.setLowStockThreshold(req.getLowStockThreshold() != null ? Math.max(0, req.getLowStockThreshold()) : 5);
    }
}
