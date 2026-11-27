package chaoyang.tong.binservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import chaoyang.tong.binservice.bin.BinFileParser;
import chaoyang.tong.binservice.bin.BinStore;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BinServiceApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private BinStore store;

    private RestClient client;

    @BeforeEach
    void setUp() throws Exception {
        client = RestClient.create("http://localhost:" + port);
        store.replace(new BinFileParser().parse(Path.of("src/test/resources/fiserv-bin-sample.txt")), "sample");
    }

    @Test
    void pingReturnsOk() {
        String body = client.get().uri("/api/v1/ping").retrieve().body(String.class);
        assertThat(body).contains("\"status\":\"ok\"").contains("bin-service");
    }

    @Test
    void healthIsUp() {
        String body = client.get().uri("/actuator/health").retrieve().body(String.class);
        assertThat(body).contains("UP");
    }

    @Test
    void looksUpCardNumber() {
        Response response = lookup("{\"cardNumber\":\"4019 1900 0000 1234\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"lowPrefix\":\"401919000000\"")
                .contains("\"bankName\":\"United Bank for Africa Ghana Limited\"")
                .contains("\"network\":\"VISA\"")
                .contains("\"fundingType\":\"DEBIT\"")
                .doesNotContain("4019190000001234");
    }

    @Test
    void looksUpCardNumberInsideRange() {
        Response response = lookup("{\"cardNumber\":\"4013-3105-1234-5678\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"lowPrefix\":\"40133101\"").contains("\"highPrefix\":\"40133109\"");
    }

    @Test
    void returns404WhenNoRangeMatches() {
        assertThat(lookup("{\"cardNumber\":\"5999999999999999\"}").status()).isEqualTo(404);
    }

    @Test
    void returns400ForInvalidCardNumber() {
        assertThat(lookup("{\"cardNumber\":\"4019\"}").status()).isEqualTo(400);
        assertThat(lookup("{\"cardNumber\":\"4019abcd00001234\"}").status()).isEqualTo(400);
        assertThat(lookup("{}").status()).isEqualTo(400);
    }

    private record Response(int status, String body) {
    }

    private Response lookup(String json) {
        return client.post().uri("/api/v1/bins/lookup")
                .contentType(MediaType.APPLICATION_JSON)
                .body(json)
                .exchange((request, response) -> new Response(
                        response.getStatusCode().value(),
                        new String(response.getBody().readAllBytes())));
    }
}
