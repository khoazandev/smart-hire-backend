package com.smarthire.backend.features.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class OAuthExchangeRequest {

    @NotBlank(message = "OAuth exchange code is required")
    private String code;
}
