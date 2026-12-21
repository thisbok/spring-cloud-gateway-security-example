package com.exec.services.apikey.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.exec.core.enums.RateLimitTier;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateApiKeyRequest {
    @NotBlank
    @Size(max = 64)
    private String clientId;

    private RateLimitTier rateLimitTier;

    @Size(max = 500)
    private String description;
}