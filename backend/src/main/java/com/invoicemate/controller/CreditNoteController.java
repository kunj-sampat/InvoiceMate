package com.invoicemate.controller;

import com.invoicemate.dto.CreditNoteRequest;
import com.invoicemate.dto.CreditNoteResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.service.CreditNoteService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/credit-notes")
public class CreditNoteController {

    private final CreditNoteService creditNoteService;

    public CreditNoteController(CreditNoteService creditNoteService) {
        this.creditNoteService = creditNoteService;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping("/paged")
    public PagedResponse<CreditNoteResponse> getPaged(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return creditNoteService.getPaged(getUserId(), search, from, to, page, size);
    }

    @GetMapping("/invoice/{invoiceId}")
    public List<CreditNoteResponse> getForInvoice(@PathVariable Long invoiceId) {
        return creditNoteService.getForInvoice(getUserId(), invoiceId);
    }

    @PostMapping
    public ResponseEntity<CreditNoteResponse> issueCreditNote(@Valid @RequestBody CreditNoteRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditNoteService.issueCreditNote(getUserId(), req));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCreditNote(@PathVariable Long id) {
        creditNoteService.deleteCreditNote(getUserId(), id);
        return ResponseEntity.noContent().build();
    }
}
