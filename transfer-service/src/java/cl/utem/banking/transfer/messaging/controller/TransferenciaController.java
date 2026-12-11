package cl.utem.banking.transfer.controller;

import cl.utem.banking.transfer.messaging.OutboxSqsS3Worker;
import cl.utem.banking.transfer.model.Transferencia;
import cl.utem.banking.transfer.service.TransferenciaSagaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/transferencias")
public class TransferenciaController {

    private final TransferenciaSagaService sagaService;
    private final OutboxSqsS3Worker worker;

    public TransferenciaController(TransferenciaSagaService sagaService, OutboxSqsS3Worker worker) {
        this.sagaService = sagaService;
        this.worker = worker;
    }

    @PostMapping
    public ResponseEntity<Transferencia> crearTransferencia(
            @RequestBody TransferenciaRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestHeader(value = "X-Simular-Falla", defaultValue = "false") boolean simularFalla,
            @RequestHeader(value = "X-Simular-Timeout", defaultValue = "false") boolean simularTimeout) {

        String key = (headerKey != null && !headerKey.trim().isEmpty()) ? headerKey : req.idempotencyKey;
        Transferencia tx = sagaService.procesarTransferencia(
                key, req.cuentaOrigen, req.cuentaDestino, req.monto, simularFalla, simularTimeout);

        HttpStatus status = "COMPENSADA".equals(tx.getEstado()) ? HttpStatus.UNPROCESSABLE_ENTITY : HttpStatus.OK;
        return ResponseEntity.status(status).body(tx);
    }

    @GetMapping
    public List<Transferencia> listarTransferencias() {
        return sagaService.listarTodas();
    }

    @GetMapping("/{id}")
    public Transferencia obtenerTransferencia(@PathVariable String id) {
        return sagaService.obtenerPorId(id);
    }

    @PostMapping("/evidencias/s3")
    public Map<String, String> respaldarEvidenciasEnS3() {
        String rutaS3 = worker.subirResumenAuditoria(sagaService.listarTodas());
        Map<String, String> resp = new LinkedHashMap<>();
        resp.put("mensaje", "Evidencias de auditoría respaldadas correctamente");
        resp.put("ubicacionS3", rutaS3);
        return resp;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity> manejarError(ResponseStatusException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", ex.getStatus().value());
        body.put("error", ex.getReason());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    public static class TransferenciaRequest {
        public String idempotencyKey;
        public String cuentaOrigen;
        public String cuentaDestino;
        public BigDecimal monto;
    }
}