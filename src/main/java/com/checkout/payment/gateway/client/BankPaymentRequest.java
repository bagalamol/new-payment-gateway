package com.checkout.payment.gateway.client;

public record BankPaymentRequest(
    String cardNumber,
    String expiryDate,
    String currency,
    int amount,
    String cvv
) {

}
