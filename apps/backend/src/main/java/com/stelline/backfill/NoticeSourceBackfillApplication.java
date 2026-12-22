package com.stelline.backfill;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import com.stelline.ServerApplication;

public final class NoticeSourceBackfillApplication {

    private NoticeSourceBackfillApplication() {
    }

    public static void main(String[] args) {
        try (var context = new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.NONE)
                .properties("stelline.backfill.source-body-enabled=true")
                .run(args)) {
            // ApplicationRunner completes the one-time backfill before run returns.
        }
    }
}
