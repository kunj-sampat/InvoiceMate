package com.invoicemate.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class InvoiceItemRequest {
    private Long productId;

    @NotBlank(message = "Item name is required")
    private String name;

    private String hsnSacCode;

    @Positive(message = "Item quantity must be at least 1")
    private int quantity;

    @PositiveOrZero(message = "Item price cannot be negative")
    private double price;

    public InvoiceItemRequest() {}

    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getHsnSacCode() { return hsnSacCode; }
    public void setHsnSacCode(String hsnSacCode) { this.hsnSacCode = hsnSacCode; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public double getPrice() { return price; }
    public void setPrice(double price) { this.price = price; }
}
