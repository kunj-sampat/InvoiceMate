package com.invoicemate.service;

import com.invoicemate.dto.ExpenseRequest;
import com.invoicemate.dto.ExpenseResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.dto.ProfitSummaryDto;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.Expense;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.Payment;
import com.invoicemate.repository.ExpenseRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.PaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ExpenseService {

    private final ExpenseRepository expenseRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;

    public ExpenseService(ExpenseRepository expenseRepository,
                          InvoiceRepository invoiceRepository,
                          PaymentRepository paymentRepository) {
        this.expenseRepository = expenseRepository;
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
    }

    public List<ExpenseResponse> getExpenses(Long userId, String category, LocalDate from, LocalDate to, String search) {
        String cat = category != null ? category.trim() : "";
        String q = search != null ? search.trim() : "";
        LocalDate fromDate = from != null ? from : LocalDate.of(1900, 1, 1);
        LocalDate toDate = to != null ? to : LocalDate.of(2999, 12, 31);
        List<Expense> list = expenseRepository.searchAndFilter(userId, cat, q, fromDate, toDate);
        return list.stream().map(ExpenseResponse::fromExpense).collect(Collectors.toList());
    }

    public PagedResponse<ExpenseResponse> getExpensesPaged(
            Long userId, String category, LocalDate from, LocalDate to, String search, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String cat = category != null ? category.trim() : "";
        String q = search != null ? search.trim() : "";
        LocalDate fromDate = from != null ? from : LocalDate.of(1900, 1, 1);
        LocalDate toDate = to != null ? to : LocalDate.of(2999, 12, 31);

        Page<Expense> paged = expenseRepository.findPagedFiltered(
                userId, cat, q, fromDate, toDate, PageRequest.of(safePage, safeSize));
        List<ExpenseResponse> mapped = paged.getContent().stream()
                .map(ExpenseResponse::fromExpense).collect(Collectors.toList());
        return PagedResponse.of(paged, mapped);
    }

    public ExpenseResponse getExpense(Long userId, Long id) {
        Expense expense = expenseRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        return ExpenseResponse.fromExpense(expense);
    }

    @Transactional
    public ExpenseResponse createExpense(Long userId, ExpenseRequest req) {
        if (req.getTitle() == null || req.getTitle().trim().isEmpty()) {
            throw new IllegalArgumentException("Expense title is required");
        }
        if (req.getAmount() == null || req.getAmount() < 0) {
            throw new IllegalArgumentException("Valid expense amount is required");
        }
        LocalDate date = req.getExpenseDate() != null ? req.getExpenseDate() : LocalDate.now();
        String cat = (req.getCategory() != null && !req.getCategory().trim().isEmpty()) ? req.getCategory().trim() : "Other";
        String method = (req.getPaymentMethod() != null && !req.getPaymentMethod().trim().isEmpty()) ? req.getPaymentMethod().trim() : "Bank Transfer";

        Expense expense = new Expense(userId, req.getTitle().trim(), cat, req.getAmount(), date, method, req.getNotes());
        Expense saved = expenseRepository.save(expense);
        return ExpenseResponse.fromExpense(saved);
    }

    @Transactional
    public ExpenseResponse updateExpense(Long userId, Long id, ExpenseRequest req) {
        Expense expense = expenseRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));

        if (req.getTitle() != null && !req.getTitle().trim().isEmpty()) {
            expense.setTitle(req.getTitle().trim());
        }
        if (req.getCategory() != null && !req.getCategory().trim().isEmpty()) {
            expense.setCategory(req.getCategory().trim());
        }
        if (req.getAmount() != null && req.getAmount() >= 0) {
            expense.setAmount(req.getAmount());
        }
        if (req.getExpenseDate() != null) {
            expense.setExpenseDate(req.getExpenseDate());
        }
        if (req.getPaymentMethod() != null) {
            expense.setPaymentMethod(req.getPaymentMethod().trim());
        }
        if (req.getNotes() != null) {
            expense.setNotes(req.getNotes());
        }

        Expense updated = expenseRepository.save(expense);
        return ExpenseResponse.fromExpense(updated);
    }

    @Transactional
    public void deleteExpense(Long userId, Long id) {
        Expense expense = expenseRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        expenseRepository.delete(expense);
    }

    public ProfitSummaryDto getProfitSummary(Long userId, LocalDate from, LocalDate to) {
        ProfitSummaryDto summary = new ProfitSummaryDto();

        // 1. Fetch Invoices in Scope (excluding estimates and drafts)
        List<Invoice> allUserInvoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, Invoice> invById = new HashMap<>();
        for (Invoice inv : allUserInvoices) {
            if (inv.getId() != null) {
                invById.put(inv.getId(), inv);
            }
        }

        List<Invoice> validInvoices = allUserInvoices.stream()
                .filter(i -> !i.isEstimate() && !i.isDraft())
                .filter(i -> from == null || to == null || (i.getInvoiceDate() != null
                        && !i.getInvoiceDate().isBefore(from) && !i.getInvoiceDate().isAfter(to)))
                .collect(Collectors.toList());

        double totalInvoiced = validInvoices.stream()
                .mapToDouble(i -> i.toInr(Math.max(0.0, i.getGrandTotal() - i.getCreditedAmount())))
                .sum();

        // 2. Fetch Actual Collected Payments (Money Received, normalized to INR)
        List<Payment> allPayments = paymentRepository.findByUserId(userId);
        double invoicePaidSum = validInvoices.stream().mapToDouble(i -> i.toInr(i.getAmountPaid())).sum();
        double paymentSum = allPayments.stream()
                .filter(p -> p.getPaymentDate() != null
                        && (from == null || !p.getPaymentDate().isBefore(from))
                        && (to == null || !p.getPaymentDate().isAfter(to)))
                .mapToDouble(p -> paymentToInr(p, invById))
                .sum();
        double totalCollected = Math.max(paymentSum, invoicePaidSum);

        // 3. Fetch Expenses
        List<Expense> expenses = (from != null && to != null)
                ? expenseRepository.findByUserIdAndExpenseDateBetweenOrderByExpenseDateDesc(userId, from, to)
                : expenseRepository.findByUserIdOrderByExpenseDateDesc(userId);

        double totalExpenses = expenses.stream().mapToDouble(Expense::getAmount).sum();

        // 4. Calculate Net Profit based on ACTUAL MONEY COLLECTED
        // Formula: Net Profit = Total Collected - Total Expenses
        double netProfit = totalCollected - totalExpenses;
        double pendingAmount = Math.max(0.0, totalInvoiced - totalCollected);
        double collectionRate = totalInvoiced > 0 ? Math.min((totalCollected / totalInvoiced) * 100.0, 100.0) : 0.0;

        summary.setTotalInvoiced(totalInvoiced);
        summary.setTotalCollected(totalCollected);
        summary.setTotalExpenses(totalExpenses);
        summary.setPendingAmount(pendingAmount);
        summary.setNetProfit(netProfit);
        summary.setCollectionRate(collectionRate);
        summary.setExpenseCount(expenses.size());
        summary.setInvoiceCount(validInvoices.size());

        // 5. Category Breakdown
        Map<String, Double> catMap = new LinkedHashMap<>();
        for (Expense e : expenses) {
            catMap.put(e.getCategory(), catMap.getOrDefault(e.getCategory(), 0.0) + e.getAmount());
        }
        summary.setCategoryTotals(catMap);

        // 6. Monthly Breakdown for Last 6 Months (Revenue vs Expenses vs Profit)
        LocalDate today = LocalDate.now();
        List<ProfitSummaryDto.MonthlyPoint> monthlyList = new ArrayList<>();

        for (int i = 5; i >= 0; i--) {
            LocalDate mStart = today.minusMonths(i).withDayOfMonth(1);
            LocalDate mEnd = mStart.plusMonths(1).minusDays(1);
            String mShort = mStart.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            String fullDate = mShort + " " + mStart.getYear();

            // Monthly Invoiced
            double mInvoiced = validInvoices.stream()
                    .filter(inv -> inv.getInvoiceDate() != null && !inv.getInvoiceDate().isBefore(mStart) && !inv.getInvoiceDate().isAfter(mEnd))
                    .mapToDouble(inv -> inv.toInr(Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount())))
                    .sum();

            // Monthly Collected (from preloaded payments and invoices, normalized to INR)
            double mPaymentSum = allPayments.stream()
                    .filter(p -> p.getPaymentDate() != null && !p.getPaymentDate().isBefore(mStart) && !p.getPaymentDate().isAfter(mEnd))
                    .mapToDouble(p -> paymentToInr(p, invById))
                    .sum();
            double mInvoicePaid = validInvoices.stream()
                    .filter(inv -> inv.getInvoiceDate() != null && !inv.getInvoiceDate().isBefore(mStart) && !inv.getInvoiceDate().isAfter(mEnd))
                    .mapToDouble(inv -> inv.toInr(inv.getAmountPaid()))
                    .sum();
            double mCollected = Math.max(mPaymentSum, mInvoicePaid);

            // Monthly Expenses (from preloaded expenses list)
            double mExpenses = expenses.stream()
                    .filter(e -> e.getExpenseDate() != null && !e.getExpenseDate().isBefore(mStart) && !e.getExpenseDate().isAfter(mEnd))
                    .mapToDouble(Expense::getAmount).sum();

            // Monthly Profit = Collected - Expenses
            double mProfit = mCollected - mExpenses;

            monthlyList.add(new ProfitSummaryDto.MonthlyPoint(mShort, fullDate, mInvoiced, mCollected, mExpenses, mProfit));
        }

        summary.setMonthlyBreakdown(monthlyList);

        return summary;
    }

    private double paymentToInr(Payment p, Map<Long, Invoice> invById) {
        if (p == null) return 0.0;
        Invoice inv = p.getInvoiceId() != null ? invById.get(p.getInvoiceId()) : null;
        return inv != null ? inv.toInr(p.getAmount()) : p.getAmount();
    }
}
