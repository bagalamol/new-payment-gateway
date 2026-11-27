package com.checkout.payment.gateway.client;

public record BankPaymentResponse(boolean authorized, String authorizationCode) {

}
