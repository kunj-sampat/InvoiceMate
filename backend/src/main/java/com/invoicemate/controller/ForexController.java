package com.invoicemate.controller;

import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.service.ForexService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/forex")
public class ForexController {

    private final ForexService forexService;

    public ForexController(ForexService forexService) {
        this.forexService = forexService;
    }

    @GetMapping("/currencies")
    public List<Map<String, String>> listCurrencies() {
        return CurrencyUtil.listSupportedCurrencies();
    }

    @GetMapping("/rate")
    public ForexService.ForexQuote getRateToInr(
            @RequestParam(defaultValue = "USD") String from,
            @RequestParam(required = false) LocalDate date) {
        return forexService.fetchRateToInr(from, date);
    }
}
