package cl.utem.banking.transfer.service;

import cl.utem.banking.transfer.client.CuentasClient;
import cl.utem.banking.transfer.exception.BusinessRejectionException;
import cl.utem.banking.transfer.model.OutboxEvent;
import cl.utem.banking.transfer.model.Transferencia;
import cl.utem.banking.transfer.repository.OutboxEventRepository;
import cl.utem.banking.transfer.repository.TransferenciaRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class TransferenciaSagaService {

    private static final Logger log = LoggerFactory.getLogger(TransferenciaSagaService.class);

    private final TransferenciaRepository transferenciaRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final CuentasClient cuentasClient;

    public TransferenciaSagaService(TransferenciaRepository transferenciaRepository,
                                    OutboxEventRepository outboxEventRepository,
                                    CuentasClient cuentasClient) {
        this.transferenciaRepository = transferenciaRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.cuentasClient = cuentasClient;
    }

    public Transferencia procesarTransferencia(String idempotencyKey, String cuentaOrigen, String cuentaDestino,
                                               BigDecimal monto, boolean simularFalla, boolean simularTimeout) {
        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Debe enviar Idempotency-Key");
        }
        if (cuentaOrigen == null || cuentaDestino == null || cuentaOrigen.equals(cuentaDestino)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cuentas origen y destino inválidas o iguales");
        }
        if (monto == null || monto.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto debe ser mayor a cero");
        }

        // Idempotencia: si la llave ya fue procesada, retorna la transferencia original sin duplicar cargos
        Optional<Transferencia> previa = transferenciaRepository.findByIdempotencyKey(idempotencyKey.trim());
        if (previa.isPresent()) {
            log.info("[IDEMPOTENCIA] Solicitud duplicada detectada para key={}. Retornando estado={}",
                    idempotencyKey, previa.get().getEstado());
            return previa.get();
        }

        // Paso 1 Saga: Persistir transferencia INICIADA + evento Outbox en una sola transacción local
        Transferencia tx = registrarInicioConOutbox(idempotencyKey.trim(), cuentaOrigen.trim(), cuentaDestino.trim(), monto);

        // Paso 2 Saga: Débito en cuenta origen
        try {
            cuentasClient.debitar(tx.getId(), tx.getCuentaOrigen(), tx.getMonto());
            tx.setEstado("DEBITADA");
            transferenciaRepository.save(tx);
        } catch (BusinessRejectionException ex) {
            actualizarEstadoConOutbox(tx, "RECHAZADA", ex.getMessage(), "TRANSFERENCIA_RECHAZADA");
            throw new ResponseStatusException(ex.getStatus(), "Transferencia rechazada: " + ex.getMessage());
        } catch (CallNotPermittedException ex) {
            actualizarEstadoConOutbox(tx, "FALLIDA_CIRCUIT_OPEN", "Circuit Breaker abierto hacia cuentas", "TRANSFERENCIA_FALLIDA");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de cuentas temporalmente no disponible (Circuit Breaker OPEN)");
        } catch (Exception ex) {
            actualizarEstadoConOutbox(tx, "FALLIDA_TIMEOUT", ex.getMessage(), "TRANSFERENCIA_FALLIDA");
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Timeout al debitar cuenta origen: " + ex.getMessage());
        }

        // Paso 3 Saga: Abono en cuenta destino con manejo de compensación y verificación ante timeout ambiguo
        try {
            cuentasClient.acreditar(tx.getId(), tx.getCuentaDestino(), tx.getMonto(), simularFalla, simularTimeout);
            actualizarEstadoConOutbox(tx, "COMPLETADA", null, "TRANSFERENCIA_COMPLETADA");
            return tx;
        } catch (BusinessRejectionException ex) {
            log.warn("[SAGA COMPENSACION] Fallo definitivo en abono tx={}: {}. Ejecutando reversa.", tx.getId(), ex.getMessage());
            ejecutarCompensacion(tx, "Fallo definitivo en abono: " + ex.getMessage());
            return tx;
        } catch (Exception ex) {
            // Manejo de timeout ambiguo: verificar antes de compensar
            log.warn("[SAGA AMBIGUEDAD] Error/Timeout en abono tx={}. Verificando estado real antes de compensar...", tx.getId());
            boolean yaAcreditado = cuentasClient.verificarMovimiento(tx.getId(), "ACREDITACION");
            if (yaAcreditado) {
                log.info("[SAGA RECUPERADA] El abono tx={} sí se aplicó en destino. Marcando COMPLETADA.", tx.getId());
                actualizarEstadoConOutbox(tx, "COMPLETADA", null, "TRANSFERENCIA_COMPLETADA");
            } else {
                log.warn("[SAGA COMPENSACION] El abono tx={} no se aplicó. Ejecutando compensación en origen.", tx.getId());
                ejecutarCompensacion(tx, "Timeout/Error de comunicación en abono: " + ex.getMessage());
            }
            return tx;
        }
    }

    @Transactional
    protected Transferencia registrarInicioConOutbox(String key, String origen, String destino, BigDecimal monto) {
        Transferencia tx = new Transferencia();
        tx.setId("TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        tx.setIdempotencyKey(key);
        tx.setCuentaOrigen(origen);
        tx.setCuentaDestino(destino);
        tx.setMonto(monto);
        tx.setEstado("INICIADA");
        transferenciaRepository.save(tx);

        outboxEventRepository.save(new OutboxEvent(tx.getId(), "TRANSFERENCIA_INICIADA", construirJsonEvento(tx)));
        return tx;
    }

    @Transactional
    protected void actualizarEstadoConOutbox(Transferencia tx, String nuevoEstado, String motivo, String tipoEvento) {
        tx.setEstado(nuevoEstado);
        tx.setMotivoFallo(motivo);
        transferenciaRepository.save(tx);
        outboxEventRepository.save(new OutboxEvent(tx.getId(), tipoEvento, construirJsonEvento(tx)));
    }

    private void ejecutarCompensacion(Transferencia tx, String motivo) {
        try {
            cuentasClient.compensar(tx.getId(), tx.getCuentaOrigen(), tx.getMonto());
            actualizarEstadoConOutbox(tx, "COMPENSADA", motivo, "TRANSFERENCIA_COMPENSADA");
        } catch (Exception compEx) {
            log.error("[SAGA ERROR CRITICO] No se pudo compensar tx={}: {}", tx.getId(), compEx.getMessage());
            actualizarEstadoConOutbox(tx, "PENDIENTE_COMPENSACION", motivo, "COMPENSACION_PENDIENTE");
        }
    }

    public List<Transferencia> listarTodas() {
        return transferenciaRepository.findAllByOrderByCreatedAtDesc();
    }

    public Transferencia obtenerPorId(String id) {
        return transferenciaRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transferencia no encontrada: " + id));
    }

    private String construirJsonEvento(Transferencia tx) {
        return String.format(
                "{\"transferenciaId\":\"%s\",\"idempotencyKey\":\"%s\",\"origen\":\"%s\",\"destino\":\"%s\",\"monto\":%s,\"estado\":\"%s\"}",
                tx.getId(), tx.getIdempotencyKey(), tx.getCuentaOrigen(), tx.getCuentaDestino(), tx.getMonto(), tx.getEstado());
    }
}