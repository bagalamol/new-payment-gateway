package com.checkout.payment.gateway.model;

import com.checkout.payment.gateway.enums.PaymentStatus;
import java.util.List;

public record ErrorResponse(PaymentStatus status, String message, List<String> errors) {

  public ErrorResponse(String message) {
    this(null, message, null);
  }

  public static ErrorResponse rejected(List<String> errors) {
    return new ErrorResponse(PaymentStatus.REJECTED, "Invalid payment request", errors);
  }
}
