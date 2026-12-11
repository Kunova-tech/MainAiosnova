package com.aiosnova.mainaios.onboarding;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.StoredOnboardingRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("database")
@ConditionalOnProperty(
        prefix = "app.aiosnova.onboarding",
        name = "enabled",
        havingValue = "true"
)
public class AiosnovaOnboardingService {

    private static final Logger log = LoggerFactory.getLogger(AiosnovaOnboardingService.class);

    private final MerchantOnboardingRequestRepository repository;
    private final RestClient client;
    private final String onboardingPath;

    public AiosnovaOnboardingService(
            MerchantOnboardingRequestRepository repository,
            @Value("${app.aiosnova.onboarding.base-url}") String baseUrl,
            @Value("${app.aiosnova.onboarding.path}") String onboardingPath,
            @Value("${app.aiosnova.onboarding.service-token}") String serviceToken
    ) {
        this.repository = repository;
        this.onboardingPath = onboardingPath;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));

        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeaders(headers -> headers.setBearerAuth(serviceToken))
                .build();

        log.info("AIOSNova onboarding target: baseUrl={}, path={}", baseUrl, onboardingPath);
    }

    public SubmissionResult submit(String requestId) {
        StoredOnboardingRequest stored = findRequest(requestId);

        if ("COMPLETED".equals(stored.status()) && stored.aiosnovaMerchantId() != null) {
            return toResult(stored);
        }

        if (!"PENDING".equals(stored.status()) || stored.aiosnovaMerchantId() != null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Onboarding request is not pending"
            );
        }

        AiosNovaOnboardingResponse response;
        try {
            response = client.post()
                    .uri(onboardingPath)
                    .header("Idempotency-Key", stored.requestId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(stored.payloadJson().getBytes(StandardCharsets.UTF_8))
                    .retrieve()
                    .body(AiosNovaOnboardingResponse.class);
        } catch (ResourceAccessException exception) {
            Throwable transport = exception.getCause();
            Throwable root = exception.getMostSpecificCause();

            log.warn(
                    "AIOSNova onboarding I/O failure: requestId={}, transport={}, "
                            + "transportDetail={}, rootCause={}, rootDetail={}",
                    stored.requestId(),
                    transport == null ? "unknown" : transport.getClass().getSimpleName(),
                    transport == null ? null : transport.getMessage(),
                    root.getClass().getSimpleName(),
                    root.getMessage()
            );

            // AIOSNova may have completed the request before the connection failed.
            return toResult(findRequest(stored.requestId()));
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 409) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "AIOSNova reported an onboarding conflict"
                );
            }
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "AIOSNova rejected the onboarding request"
            );
        } catch (RestClientException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "Unable to read the AIOSNova onboarding response"
            );
        }

        if (response == null || response.merchantId() == null || response.merchantId().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "AIOSNova response is missing merchantId"
            );
        }

        String merchantId = response.merchantId();

        if (!repository.markCompleted(stored.requestId(), merchantId)) {
            StoredOnboardingRequest current = findRequest(stored.requestId());
            if (!"COMPLETED".equals(current.status())
                    || !merchantId.equals(current.aiosnovaMerchantId())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Stored onboarding result does not match AIOSNova"
                );
            }
            return toResult(current);
        }

        return new SubmissionResult(stored.requestId(), "COMPLETED", merchantId);
    }

    private StoredOnboardingRequest findRequest(String requestId) {
        return repository.findByRequestId(requestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Onboarding request not found"
                ));
    }

    private static SubmissionResult toResult(StoredOnboardingRequest request) {
        return new SubmissionResult(
                request.requestId(), request.status(), request.aiosnovaMerchantId()
        );
    }

    public record AiosNovaOnboardingResponse(String merchantId) {}

    public record SubmissionResult(String requestId, String status, String aiosnovaMerchantId) {}
}