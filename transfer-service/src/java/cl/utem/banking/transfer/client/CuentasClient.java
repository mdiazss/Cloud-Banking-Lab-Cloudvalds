package cl.utem.banking.transfer.client;

import cl.utem.banking.transfer.exception.BusinessRejectionException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class CuentasClient {

    private final RestTemplate restTemplate;
    private final String baseUrl;

    public CuentasClient(RestTemplate restTemplate, @Value("${cuentas.service.url}") String baseUrl) {
        this.restTemplate = restTemplate;
        this.baseUrl = baseUrl;
    }

    @CircuitBreaker(name = "cuentasService")
    @Retry(name = "cuentasService")
    public void debitar(String transferenciaId, String numeroCuenta, BigDecimal monto) {
        ejecutarPost("/cuentas/debitar", transferenciaId, numeroCuenta, monto, false, false);
    }

    @CircuitBreaker(name = "cuentasService")
    @Retry(name = "cuentasService")
    public void acreditar(String transferenciaId, String numeroCuenta, BigDecimal monto,
                          boolean simularFalla, boolean simularTimeout) {
        ejecutarPost("/cuentas/acreditar", transferenciaId, numeroCuenta, monto, simularFalla, simularTimeout);
    }

    @CircuitBreaker(name = "cuentasService")
    @Retry(name = "cuentasService")
    public void compensar(String transferenciaId, String numeroCuenta, BigDecimal monto) {
        ejecutarPost("/cuentas/compensar", transferenciaId, numeroCuenta, monto, false, false);
    }

    public boolean verificarMovimiento(String transferenciaId, String tipo) {
        try {
            ResponseEntity resp = restTemplate.getForEntity(
                    baseUrl + "/cuentas/movimientos/" + transferenciaId + "/" + tipo, Map.class);
            if (resp.getBody() != null && resp.getBody().get("registrado") instanceof Boolean) {
                return (Boolean) resp.getBody().get("registrado");
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private void ejecutarPost(String path, String transferenciaId, String numeroCuenta, BigDecimal monto,
                              boolean simularFalla, boolean simularTimeout) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (simularFalla) headers.set("X-Simular-Falla", "true");
        if (simularTimeout) headers.set("X-Simular-Timeout", "true");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transferenciaId", transferenciaId);
        body.put("numeroCuenta", numeroCuenta);
        body.put("monto", monto);

        try {
            restTemplate.exchange(baseUrl + path, HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
        } catch (HttpClientErrorException ex) {
            throw new BusinessRejectionException(ex.getStatusCode(), ex.getResponseBodyAsString());
        }
    }
}