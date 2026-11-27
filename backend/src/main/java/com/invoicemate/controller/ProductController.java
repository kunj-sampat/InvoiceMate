package com.invoicemate.controller;

import com.invoicemate.dto.PagedResponse;
import com.invoicemate.dto.ProductRequest;
import com.invoicemate.dto.StockMovementDto;
import com.invoicemate.model.Product;
import com.invoicemate.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping
    public List<Product> getProducts(@RequestParam(required = false) String search) {
        if (search != null && !search.isEmpty()) {
            return productService.searchProducts(getUserId(), search);
        }
        return productService.getProducts(getUserId());
    }

    @GetMapping("/paged")
    public PagedResponse<Product> getProductsPaged(
            @RequestParam(required = false) String search,
            @RequestParam(required = false, defaultValue = "ALL") String category,
            @RequestParam(required = false, defaultValue = "ALL") String stockFilter,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return productService.getProductsPaged(getUserId(), search, category, stockFilter, page, size);
    }

    @GetMapping("/{id}")
    public Product getProduct(@PathVariable Long id) {
        return productService.getProduct(getUserId(), id);
    }

    @PostMapping("/bulk")
    public List<Product> bulkCreateProducts(@Valid @RequestBody List<@Valid ProductRequest> requests) {
        return productService.bulkUpsertProducts(getUserId(), requests);
    }

    @PostMapping
    public Product createProduct(@Valid @RequestBody ProductRequest req) {
        return productService.createProduct(getUserId(), req);
    }

    @PutMapping("/{id}")
    public Product updateProduct(@PathVariable Long id, @Valid @RequestBody ProductRequest req) {
        return productService.updateProduct(getUserId(), id, req);
    }

    @PatchMapping("/{id}/stock")
    public Product adjustStock(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        int delta = body.containsKey("delta") ? ((Number) body.get("delta")).intValue() : 0;
        String reason = body.containsKey("reason") ? (String) body.get("reason") : null;
        String reference = body.containsKey("reference") ? (String) body.get("reference") : null;
        String note = body.containsKey("note") ? (String) body.get("note") : null;
        return productService.adjustStock(getUserId(), id, delta, reason, reference, note);
    }

    // ── Stock Movement History ────────────────────────────────────────────────
    @GetMapping("/movements")
    public List<StockMovementDto> getAllMovements() {
        return productService.getMovements(getUserId(), null);
    }

    @GetMapping("/{id}/movements")
    public List<StockMovementDto> getProductMovements(@PathVariable Long id) {
        return productService.getMovements(getUserId(), id);
    }

    @DeleteMapping("/{id}")
    public void deleteProduct(@PathVariable Long id) {
        productService.deleteProduct(getUserId(), id);
    }
}
