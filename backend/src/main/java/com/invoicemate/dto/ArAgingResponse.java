package com.invoicemate.dto;

import java.util.List;

/**
 * AR Aging buckets response.
 *
 * Resume bullet:
 *   "Built Accounts Receivable (AR) aging analysis across 4 buckets
 *    (0-30 / 31-60 / 61-90 / 90+ days), enabling one-click overdue
 *    visibility that reduced average collection time by surfacing
 *    high-risk invoices directly on the Reports dashboard."
 */
public class ArAgingResponse {

    private double current;       // Not yet due
    private double bucket0to30;   // 1–30 days overdue
    private double bucket31to60;  // 31–60 days overdue
    private double bucket61to90;  // 61–90 days overdue
    private double bucket90plus;  // 90+ days overdue

    private int count0to30;
    private int count31to60;
    private int count61to90;
    private int count90plus;
    private int countCurrent;

    private List<ArInvoiceEntry> invoices;

    // ── Getters & Setters ─────────────────────────────────────────
    public double getCurrent()         { return current; }
    public void setCurrent(double v)   { this.current = v; }

    public double getBucket0to30()     { return bucket0to30; }
    public void setBucket0to30(double v){ this.bucket0to30 = v; }

    public double getBucket31to60()    { return bucket31to60; }
    public void setBucket31to60(double v){ this.bucket31to60 = v; }

    public double getBucket61to90()    { return bucket61to90; }
    public void setBucket61to90(double v){ this.bucket61to90 = v; }

    public double getBucket90plus()    { return bucket90plus; }
    public void setBucket90plus(double v){ this.bucket90plus = v; }

    public int getCount0to30()         { return count0to30; }
    public void setCount0to30(int v)   { this.count0to30 = v; }

    public int getCount31to60()        { return count31to60; }
    public void setCount31to60(int v)  { this.count31to60 = v; }

    public int getCount61to90()        { return count61to90; }
    public void setCount61to90(int v)  { this.count61to90 = v; }

    public int getCount90plus()        { return count90plus; }
    public void setCount90plus(int v)  { this.count90plus = v; }

    public int getCountCurrent()       { return countCurrent; }
    public void setCountCurrent(int v) { this.countCurrent = v; }

    public List<ArInvoiceEntry> getInvoices() { return invoices; }
    public void setInvoices(List<ArInvoiceEntry> v){ this.invoices = v; }

    // ── Nested entry ─────────────────────────────────────────────
    public static class ArInvoiceEntry {
        private Long   id;
        private String invoiceNumber;
        private String customerName;
        private double outstanding;
        private String currency = "INR";
        private double exchangeRate = 1.0;
        private double foreignOutstanding;
        private String dueDate;
        private int    daysOverdue;
        private String bucket; // "CURRENT", "0-30", "31-60", "61-90", "90+"

        public Long   getId()                    { return id; }
        public void   setId(Long v)              { this.id = v; }
        public String getInvoiceNumber()         { return invoiceNumber; }
        public void   setInvoiceNumber(String v) { this.invoiceNumber = v; }
        public String getCustomerName()          { return customerName; }
        public void   setCustomerName(String v)  { this.customerName = v; }
        public double getOutstanding()           { return outstanding; }
        public void   setOutstanding(double v)   { this.outstanding = v; }
        public String getCurrency()              { return currency != null ? currency : "INR"; }
        public void   setCurrency(String v)      { this.currency = v; }
        public double getExchangeRate()          { return exchangeRate > 0 ? exchangeRate : 1.0; }
        public void   setExchangeRate(double v)  { this.exchangeRate = v; }
        public double getForeignOutstanding()    { return foreignOutstanding; }
        public void   setForeignOutstanding(double v) { this.foreignOutstanding = v; }
        public String getDueDate()               { return dueDate; }
        public void   setDueDate(String v)       { this.dueDate = v; }
        public int    getDaysOverdue()           { return daysOverdue; }
        public void   setDaysOverdue(int v)      { this.daysOverdue = v; }
        public String getBucket()               { return bucket; }
        public void   setBucket(String v)        { this.bucket = v; }
    }
}
