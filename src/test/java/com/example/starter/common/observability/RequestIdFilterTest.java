package com.example.starter.common.observability;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestIdFilterTest {
    private final RequestIdFilter filter = new RequestIdFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void preservesValidIdAndRestoresPreviousContext() throws Exception {
        request.addHeader(RequestIdFilter.HEADER, "client-123_abc.1");
        MDC.put(RequestIdFilter.MDC_KEY, "outer");
        filter.doFilter(request, response, (req, res) ->
                assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isEqualTo("client-123_abc.1"));
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("client-123_abc.1");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isEqualTo("outer");
    }

    @Test
    void generatesIdForMissingOrUnsafeInput() throws Exception {
        for (String input : new String[]{null, "", "a".repeat(65), "bad\r\nheader", "two words"}) {
            request.removeHeader(RequestIdFilter.HEADER);
            if (input != null) request.addHeader(RequestIdFilter.HEADER, input);
            filter.doFilter(request, response, (req, res) ->
                    assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNotBlank());
            String generated = response.getHeader(RequestIdFilter.HEADER);
            assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
            assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
        }
    }

    @Test
    void setsHeaderBeforeDownstreamRejection() throws Exception {
        request.addHeader(RequestIdFilter.HEADER, "rejected-request");
        filter.doFilter(request, response, (req, res) ->
                ((MockHttpServletResponse) res).sendError(401));
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("rejected-request");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void cleansUpWhenDownstreamThrows() {
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new ServletException("failure");
        })).isInstanceOf(ServletException.class);
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isNotBlank();
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }
}
