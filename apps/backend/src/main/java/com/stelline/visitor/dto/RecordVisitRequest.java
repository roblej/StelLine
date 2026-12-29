package com.stelline.visitor.dto;

import jakarta.validation.constraints.Size;

public record RecordVisitRequest(
        @Size(max = 255) String path,
        @Size(max = 512) String referrer
) {
}
