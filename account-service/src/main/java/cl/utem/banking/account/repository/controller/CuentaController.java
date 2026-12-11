package cl.utem.banking.account.controller;

import cl.utem.banking.account.model.Cuenta;
import cl.utem.banking.account.model.Movimiento;
import cl.utem.banking.account.service.CuentaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/cuentas")
public class CuentaController {

    private final CuentaService cuentaService;

    public CuentaController(CuentaService cuentaService) {
        this.cuentaService = cuentaService;
    }

    @PostMapping
    public ResponseEntity<Cuenta> crearCuenta(@RequestBody CrearCuentaRequest req) {
        Cuenta creada = cuentaService.crearCuenta(req.numeroCuenta, req.titular, req.saldoInicial);
        return ResponseEntity.status(HttpStatus.CREATED).body(creada);
    }

    @GetMapping
    public List<Cuenta> listarCuentas() {
        return cuentaService.listarCuentas();
    }

    @GetMapping("/{numeroCuenta}/saldo")
    public Map<String, Object> consultarSaldo(@PathVariable String numeroCuenta) {
        Cuenta c = cuentaService.obtenerCuenta(numeroCuenta);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("numeroCuenta", c.getNumeroCuenta());
        resp.put("titular", c.getTitular());
        resp.put("saldo", c.getSaldo());
        resp.put("estado", c.getEstado());
        return resp;
    }

    @GetMapping("/{numeroCuenta}/movimientos")
    public List<Movimiento> historialMovimientos(@PathVariable String numeroCuenta) {
        return cuentaService.obtenerMovimientos(numeroCuenta);
    }

    @PostMapping("/debitar")
    public Cuenta debitar(@RequestBody OperacionMontoRequest req) {
        return cuentaService.debitar(req.transferenciaId, req.numeroCuenta, req.monto);
    }

    @PostMapping("/acreditar")
    public Cuenta acreditar(
            @RequestBody OperacionMontoRequest req,
            @RequestHeader(value = "X-Simular-Falla", defaultValue = "false") boolean simularFalla,
            @RequestHeader(value = "X-Simular-Timeout", defaultValue = "false") boolean simularTimeout) {
        return cuentaService.acreditar(req.transferenciaId, req.numeroCuenta, req.monto, simularFalla, simularTimeout);
    }

    @PostMapping("/compensar")
    public Cuenta compensar(@RequestBody OperacionMontoRequest req) {
        return cuentaService.compensar(req.transferenciaId, req.numeroCuenta, req.monto);
    }

    @GetMapping("/movimientos/{transferenciaId}/{tipo}")
    public Map<String, Object> verificarMovimiento(@PathVariable String transferenciaId, @PathVariable String tipo) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("transferenciaId", transferenciaId);
        resp.put("tipo", tipo.toUpperCase());
        resp.put("registrado", cuentaService.existeMovimiento(transferenciaId, tipo));
        return resp;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity> manejarError(ResponseStatusException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", ex.getStatus().value());
        body.put("error", ex.getReason());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    public static class CrearCuentaRequest {
        public String numeroCuenta;
        public String titular;
        public BigDecimal saldoInicial;
    }

    public static class OperacionMontoRequest {
        public String transferenciaId;
        public String numeroCuenta;
        public BigDecimal monto;
    }
}