package com.checkout.payment.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * End-to-end tests: real gateway over HTTP talking to the real bank simulator (mountebank) in
 * Docker, using the same imposter config as docker-compose. Nothing is mocked.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class PaymentGatewayIntegrationTest {

  private static final int BANK_PORT = 8080;
  private static final int NEXT_YEAR = YearMonth.now().getYear() + 1;

  @Container
  static final GenericContainer<?> BANK_SIMULATOR =
      new GenericContainer<>(DockerImageName.parse("bbyars/mountebank:2.8.1"))
          .withCopyFileToContainer(
              MountableFile.forHostPath("imposters/bank_simulator.ejs"),
              "/imposters/bank_simulator.ejs")
          .withCommand("--configfile", "/imposters/bank_simulator.ejs", "--allowInjection")
          .withExposedPorts(BANK_PORT)
          .waitingFor(Wait.forListeningPorts(BANK_PORT));

  @DynamicPropertySource
  static void add(DynamicPropertyRegistry registry) {
    registry.add("bank.simulator.url", () -> "http://" + BANK_SIMULATOR.getHost() + ":"
        + BANK_SIMULATOR.getMappedPort(BANK_PORT));
  }

  @Autowired
  private TestRestTemplate restTemplate;

  @Test
  void cardEndingInOddDigitIsAuthorizedAndCanBeRetrieved() {
    ResponseEntity<String> created = postPayment("2222405343248877");

    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat((String) read(created, "$.status")).isEqualTo("Authorized");
    assertThat((String) read(created, "$.card_number_last_four")).isEqualTo("8877");

    String id = read(created, "$.id");
    ResponseEntity<String> fetched = restTemplate.getForEntity("/payments/" + id, String.class);

    assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat((String) read(fetched, "$.id")).isEqualTo(id);
    assertThat((String) read(fetched, "$.status")).isEqualTo("Authorized");
  }

  @Test
  void cardEndingInEvenDigitIsDeclined() {
    ResponseEntity<String> response = postPayment("2222405343248112");

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat((String) read(response, "$.status")).isEqualTo("Declined");
  }

  @Test
  void cardEndingInZeroMakesBankUnavailableAndReturns502() {
    ResponseEntity<String> response = postPayment("2222405343248870");

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    assertThat((String) read(response, "$.message"))
        .isEqualTo("Acquiring bank unavailable, please retry");
  }

  @Test
  void invalidRequestIsRejected() {
    ResponseEntity<String> response = post("""
        {"card_number": "123", "expiry_month": 13, "expiry_year": 2000,
         "currency": "JPY", "amount": 100, "cvv": "1"}
        """);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat((String) read(response, "$.status")).isEqualTo("Rejected");
  }

  private ResponseEntity<String> postPayment(String cardNumber) {
    return post(String.format("""
        {"card_number": "%s", "expiry_month": 4, "expiry_year": %d,
         "currency": "GBP", "amount": 100, "cvv": "123"}
        """, cardNumber, NEXT_YEAR));
  }

  private ResponseEntity<String> post(String json) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return restTemplate.postForEntity("/payments", new HttpEntity<>(json, headers), String.class);
  }

  private static <T> T read(ResponseEntity<String> response, String path) {
    return JsonPath.read(response.getBody(), path);
  }
}
