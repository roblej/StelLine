package com.stelline.naver.controller;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.service.CafeArticleTitleSearchService;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Validated
@RestController
@RequestMapping("/api/v1/naver/cafe-articles")
public class CafeArticleSearchController {

    private final CafeArticleTitleSearchService searchService;

    public CafeArticleSearchController(CafeArticleTitleSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/exact-match")
    public CafeArticleSearchResult exactMatch(
            @RequestParam
            @NotBlank
            @Size(max = 200)
            String title
    ) {
        return searchService.searchExactTitle(title);
    }
}
