package com.checkout.payment.gateway.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.client.BankClient;
import com.checkout.payment.gateway.client.BankPaymentResponse;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.model.PaymentResponse;
import com.checkout.payment.gateway.repository.PaymentsRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentGatewayControllerTest {

  private static final int NEXT_YEAR = YearMonth.now().getYear() + 1;

  @Autowired
  private MockMvc mvc;
  @Autowired
  private PaymentsRepository paymentsRepository;
  @MockBean
  private BankClient bankClient;

  @Test
  void whenPaymentWithIdExistThenCorrectPaymentIsReturned() throws Exception {
    PaymentResponse payment = new PaymentResponse(UUID.randomUUID(), PaymentStatus.AUTHORIZED,
        "9876", 7, NEXT_YEAR, "EUR", 1500);
    paymentsRepository.add(payment);

    mvc.perform(get("/payments/" + payment.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(payment.id().toString()))
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.card_number_last_four").value("9876"))
        .andExpect(jsonPath("$.expiry_month").value(7))
        .andExpect(jsonPath("$.expiry_year").value(NEXT_YEAR))
        .andExpect(jsonPath("$.currency").value("EUR"))
        .andExpect(jsonPath("$.amount").value(1500));
  }

  @Test
  void whenPaymentWithIdDoesNotExistThen404IsReturned() throws Exception {
    mvc.perform(get("/payments/" + UUID.randomUUID()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("Payment not found"));
  }

  @Test
  void whenBankAuthorizesThenPaymentIsAuthorizedAndCanBeRetrieved() throws Exception {
    when(bankClient.authorize(any())).thenReturn(new BankPaymentResponse(true, "auth-91b2e4"));

    String body = mvc.perform(post("/payments")
            .contentType(MediaType.APPLICATION_JSON)
            .content(paymentJson("2222405343248877", 9, NEXT_YEAR, "GBP", 4999, "321")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.card_number_last_four").value("8877"))
        .andExpect(jsonPath("$.card_number").doesNotExist())
        .andExpect(jsonPath("$.cvv").doesNotExist())
        .andReturn().getResponse().getContentAsString();

    String id = JsonPath.read(body, "$.id");
    mvc.perform(get("/payments/" + id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.amount").value(4999));
  }

  @Test
  void whenBankDeclinesThenPaymentIsDeclined() throws Exception {
    when(bankClient.authorize(any())).thenReturn(new BankPaymentResponse(false, ""));

    mvc.perform(post("/payments")
            .contentType(MediaType.APPLICATION_JSON)
            .content(paymentJson("2222405343248112", 1, NEXT_YEAR, "USD", 75000, "789")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("Declined"))
        .andExpect(jsonPath("$.card_number_last_four").value("8112"));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{}",
      "not json",
      // card number too short, too long, not numeric
      "{\"card_number\":\"1234567890123\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"123\"}",
      "{\"card_number\":\"12345678901234567890\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"123\"}",
      "{\"card_number\":\"2222405343abcd77\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"123\"}",
      // invalid expiry month
      "{\"card_number\":\"2222405343248877\",\"expiry_month\":13,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"123\"}",
      // unsupported currency
      "{\"card_number\":\"2222405343248877\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"CHF\",\"amount\":100,\"cvv\":\"123\"}",
      // amount not an integer
      "{\"card_number\":\"2222405343248877\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":10.5,\"cvv\":\"123\"}",
      // cvv too short, not numeric
      "{\"card_number\":\"2222405343248877\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"12\"}",
      "{\"card_number\":\"2222405343248877\",\"expiry_month\":4,\"expiry_year\":2098,\"currency\":\"GBP\",\"amount\":100,\"cvv\":\"12a\"}"
  })
  void whenRequestIsInvalidThenPaymentIsRejectedWithoutCallingBank(String json) throws Exception {
    mvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value("Rejected"))
        .andExpect(jsonPath("$.errors").isNotEmpty());

    verify(bankClient, never()).authorize(any());
  }

  @Test
  void whenCardHasExpiredThenPaymentIsRejected() throws Exception {
    YearMonth lastMonth = YearMonth.now().minusMonths(1);

    mvc.perform(post("/payments")
            .contentType(MediaType.APPLICATION_JSON)
            .content(paymentJson("2222405343248877", lastMonth.getMonthValue(),
                lastMonth.getYear(), "GBP", 100, "123")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value("Rejected"))
        .andExpect(jsonPath("$.errors[0]")
            .value("expiry_date_in_future card expiry date must be in the future"));

    verify(bankClient, never()).authorize(any());
  }

  @Test
  void whenBankIsUnavailableThen502IsReturned() throws Exception {
    when(bankClient.authorize(any())).thenThrow(new BankUnavailableException("503 from bank"));

    mvc.perform(post("/payments")
            .contentType(MediaType.APPLICATION_JSON)
            .content(paymentJson("2222405343248870", 6, NEXT_YEAR, "EUR", 250, "654")))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.message").value("Acquiring bank unavailable, please retry"));
  }

  private static String paymentJson(String cardNumber, int month, int year, String currency,
      int amount, String cvv) {
    return String.format("""
        {
          "card_number": "%s",
          "expiry_month": %d,
          "expiry_year": %d,
          "currency": "%s",
          "amount": %d,
          "cvv": "%s"
        }
        """, cardNumber, month, year, currency, amount, cvv);
  }
}
