package com.example.debitcard.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Relative URIs as the spec shows them (`/v1/...`): the context path is the API version. */
@Component
public class ApiPaths {

    private final String base;

    public ApiPaths(@Value("${server.servlet.context-path:}") String contextPath) {
        this.base = contextPath;
    }

    public String application(UUID id) {
        return base + "/debit-card-applications/" + id;
    }

    public String actions(UUID id) {
        return application(id) + "/actions";
    }

    public String document(String id, String version) {
        return base + "/documents/" + id + "/" + version;
    }
}
