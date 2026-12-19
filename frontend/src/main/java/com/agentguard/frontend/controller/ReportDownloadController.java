package com.agentguard.frontend.controller;

import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.service.BinaryApiResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Proxies protected PDFs server-side so the browser never receives a bearer token. */
@RestController
@RequestMapping("/downloads")
public class ReportDownloadController {

    private final BackendClient backendClient;

    public ReportDownloadController(BackendClient backendClient) {
        this.backendClient = backendClient;
    }

    @GetMapping("/runs/{id}")
    public ResponseEntity<byte[]> run(@PathVariable int id) {
        var response = backendClient.exportRun(id);
        if (!response.successful()) {
            int code = response.statusCode();
            return ResponseEntity.status(code>=400 && code<500 ? code : 502).build();
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL,"no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=run-"+id+".json")
                .body(response.body().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @GetMapping("/{reportId}")
    public ResponseEntity<byte[]> download(@PathVariable long reportId) {
        BinaryApiResponse response = backendClient.downloadReport(reportId);
        if (!response.successful()) {
            HttpStatus status = response.statusCode() == 401 ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_GATEWAY;
            return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN)
                    .body(response.error().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=agentguard-assessment-" + reportId + ".pdf")
                .body(response.body());
    }
}
