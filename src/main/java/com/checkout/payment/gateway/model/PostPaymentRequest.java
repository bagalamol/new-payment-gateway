package com.checkout.payment.gateway.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.YearMonth;

@JsonNaming(SnakeCaseStrategy.class)
public record PostPaymentRequest(
    @NotBlank
    @Pattern(regexp = "\\d{14,19}", message = "must be 14-19 numeric characters")
    String cardNumber,

    @NotNull
    @Min(1)
    @Max(12)
    Integer expiryMonth,

    @NotNull
    Integer expiryYear,

    @NotBlank
    @Pattern(regexp = "GBP|USD|EUR", message = "must be one of GBP, USD, EUR")
    String currency,

    @NotNull
    @Min(1)
    Integer amount,

    @NotBlank
    @Pattern(regexp = "\\d{3,4}", message = "must be 3-4 numeric characters")
    String cvv
) {

  @JsonIgnore
  @AssertTrue(message = "card expiry date must be in the future")
  public boolean isExpiryDateInFuture() {
    if (expiryMonth == null || expiryYear == null || expiryMonth < 1 || expiryMonth > 12) {
      return true; // reported by the field level checks
    }
    return YearMonth.of(expiryYear, expiryMonth).isAfter(YearMonth.now());
  }

  public String cardNumberLastFour() {
    return cardNumber.substring(cardNumber.length() - 4);
  }

  @Override
  public String toString() {
    return "PostPaymentRequest{" +
        "cardNumberLastFour=" + (cardNumber != null && cardNumber.length() >= 4
            ? cardNumberLastFour() : null) +
        ", expiryMonth=" + expiryMonth +
        ", expiryYear=" + expiryYear +
        ", currency='" + currency + '\'' +
        ", amount=" + amount +
        '}';
  }
}
