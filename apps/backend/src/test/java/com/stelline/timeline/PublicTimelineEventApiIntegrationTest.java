package com.stelline.timeline;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.notice.domain.Notice;
import com.stelline.notice.domain.SourceCompleteness;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.dto.PublishTimelineEventRequest;
import com.stelline.timeline.repository.TimelineEventRepository;
import com.stelline.timeline.service.TimelineEventService;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PublicTimelineEventApiIntegrationTest {

    private static final Instant BASE = Instant.parse("2026-08-01T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NoticeRepository noticeRepository;

    @Autowired
    private TimelineEventRepository timelineEventRepository;

    @Autowired
    private TimelineEventService timelineEventService;

    @Test
    void publicTimelineResponseContainsCuratedFieldsOnly() throws Exception {
        Notice notice = noticeRepository.saveAndFlush(new Notice(
                29424353L,
                2001L,
                false,
                "https://cafe.naver.com/stelllive/2001",
                "원문 제목",
                "원문 요약",
                SourceCompleteness.PARTIAL,
                BASE,
                "원문 작성자",
                BASE
        ));
        notice.enrichSourceBody("MEMBER_ONLY_SECRET_BODY", BASE.plusSeconds(60));
        noticeRepository.saveAndFlush(notice);

        TimelineEvent draft = timelineEventRepository.saveAndFlush(
                TimelineEvent.draft(notice, "공개 초안 제목")
        );
        timelineEventService.publish(
                draft.getId(),
                new PublishTimelineEventRequest(
                        "공개 일정 제목",
                        "관리자가 검수한 공개 설명",
                        TimelineCategory.OFFLINE_EVENT,
                        Instant.parse("2026-08-10T03:00:00Z"),
                        Instant.parse("2026-08-12T14:59:00Z"),
                        false,
                        "서울",
                        "공식 스토어",
                        0L
                )
        );

        mockMvc.perform(get("/api/v1/timeline-events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").isNumber())
                .andExpect(jsonPath("$[0].sourceUrl").value("https://cafe.naver.com/stelllive/2001"))
                .andExpect(jsonPath("$[0].displayTitle").value("공개 일정 제목"))
                .andExpect(jsonPath("$[0].description").value("관리자가 검수한 공개 설명"))
                .andExpect(jsonPath("$[0].category").value("OFFLINE_EVENT"))
                .andExpect(jsonPath("$[0].startsAt").exists())
                .andExpect(jsonPath("$[0].endsAt").exists())
                .andExpect(jsonPath("$[0].allDay").value(false))
                .andExpect(jsonPath("$[0].location").value("서울"))
                .andExpect(jsonPath("$[0].salesChannel").value("공식 스토어"))
                .andExpect(jsonPath("$[0].publishedAt").exists())
                .andExpect(jsonPath("$[0].sourceDescription").doesNotExist())
                .andExpect(jsonPath("$[0].sourceBody").doesNotExist())
                .andExpect(jsonPath("$[0].authorName").doesNotExist())
                .andExpect(jsonPath("$[0].sourceTitle").doesNotExist())
                .andExpect(jsonPath("$[0].sourcePublishedAt").doesNotExist())
                .andExpect(jsonPath("$[0].articleId").doesNotExist())
                .andExpect(jsonPath("$[0].status").doesNotExist())
                .andExpect(jsonPath("$[0].createdAt").doesNotExist())
                .andExpect(jsonPath("$[0].updatedAt").doesNotExist())
                .andExpect(jsonPath("$[0].version").doesNotExist())
                .andExpect(content().string(not(containsString("MEMBER_ONLY_SECRET_BODY"))));
    }
}
