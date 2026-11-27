package com.checkout.payment.gateway.client;

import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Component
public class BankClient {

  private final RestTemplate restTemplate;
  private final String bankUrl;

  public BankClient(RestTemplate restTemplate, @Value("${bank.simulator.url}") String bankUrl) {
    this.restTemplate = restTemplate;
    this.bankUrl = bankUrl;
  }

  public BankPaymentResponse authorize(PostPaymentRequest request) {
    BankPaymentRequest bankRequest = new BankPaymentRequest(
        request.cardNumber(),
        String.format("%02d/%d", request.expiryMonth(), request.expiryYear()),
        request.currency(),
        request.amount(),
        request.cvv());

    try {
      BankPaymentResponse response =
          restTemplate.postForObject(bankUrl + "/payments", bankRequest, BankPaymentResponse.class);
      if (response == null) {
        throw new BankUnavailableException("Empty response from acquiring bank");
      }
      return response;
    } catch (RestClientException e) {
      throw new BankUnavailableException("Acquiring bank call failed: " + e.getMessage());
    }
  }
}
