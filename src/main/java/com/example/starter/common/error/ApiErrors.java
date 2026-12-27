package com.example.starter.common.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.*;

import java.io.IOException;

public final class ApiErrors {
    private ApiErrors() {}

    public static void write(ObjectMapper mapper, HttpServletResponse response,
                             int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(),
                ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), detail));
    }
}
