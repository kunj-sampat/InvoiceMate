package com.invoicemate.dto;

import org.springframework.data.domain.Page;
import java.util.List;
import java.util.Map;

/**
 * Generic paginated response wrapper for server-side Pageable APIs.
 */
public class PagedResponse<T> {
    private List<T> content;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
    private boolean first;
    private boolean last;
    private Map<String, Object> summary;

    public PagedResponse() {}

    public static <E, T> PagedResponse<T> of(Page<E> pageData, List<T> mappedContent) {
        return of(pageData, mappedContent, null);
    }

    public static <E, T> PagedResponse<T> of(Page<E> pageData, List<T> mappedContent, Map<String, Object> summary) {
        PagedResponse<T> res = new PagedResponse<>();
        res.setContent(mappedContent);
        res.setPage(pageData.getNumber());
        res.setSize(pageData.getSize());
        res.setTotalElements(pageData.getTotalElements());
        res.setTotalPages(pageData.getTotalPages());
        res.setFirst(pageData.isFirst());
        res.setLast(pageData.isLast());
        res.setSummary(summary);
        return res;
    }

    public List<T> getContent() { return content; }
    public void setContent(List<T> content) { this.content = content; }
    public int getPage() { return page; }
    public void setPage(int page) { this.page = page; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public long getTotalElements() { return totalElements; }
    public void setTotalElements(long totalElements) { this.totalElements = totalElements; }
    public int getTotalPages() { return totalPages; }
    public void setTotalPages(int totalPages) { this.totalPages = totalPages; }
    public boolean isFirst() { return first; }
    public void setFirst(boolean first) { this.first = first; }
    public boolean isLast() { return last; }
    public void setLast(boolean last) { this.last = last; }
    public Map<String, Object> getSummary() { return summary; }
    public void setSummary(Map<String, Object> summary) { this.summary = summary; }
}
