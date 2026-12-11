package cl.utem.banking.account.service;

import cl.utem.banking.account.model.Cuenta;
import cl.utem.banking.account.model.Movimiento;
import cl.utem.banking.account.repository.CuentaRepository;
import cl.utem.banking.account.repository.MovimientoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
public class CuentaService {

    private final CuentaRepository cuentaRepository;
    private final MovimientoRepository movimientoRepository;

    public CuentaService(CuentaRepository cuentaRepository, MovimientoRepository movimientoRepository) {
        this.cuentaRepository = cuentaRepository;
        this.movimientoRepository = movimientoRepository;
    }

    @Transactional
    public Cuenta crearCuenta(String numeroCuenta, String titular, BigDecimal saldoInicial) {
        if (numeroCuenta == null || numeroCuenta.trim().isEmpty() || titular == null || titular.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "numeroCuenta y titular son obligatorios");
        }
        if (saldoInicial == null || saldoInicial.compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El saldo inicial no puede ser negativo");
        }
        if (cuentaRepository.findByNumeroCuenta(numeroCuenta).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La cuenta " + numeroCuenta + " ya existe");
        }
        return cuentaRepository.save(new Cuenta(numeroCuenta.trim(), titular.trim(), saldoInicial));
    }

    public List<Cuenta> listarCuentas() {
        return cuentaRepository.findAll();
    }

    public Cuenta obtenerCuenta(String numeroCuenta) {
        return cuentaRepository.findByNumeroCuenta(numeroCuenta)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuenta no encontrada: " + numeroCuenta));
    }

    public List<Movimiento> obtenerMovimientos(String numeroCuenta) {
        Cuenta cuenta = obtenerCuenta(numeroCuenta);
        return movimientoRepository.findByCuentaIdOrderByFechaDesc(cuenta.getId());
    }

    @Transactional
    public Cuenta debitar(String transferenciaId, String numeroCuenta, BigDecimal monto) {
        validarMontoPositivo(monto);

        Optional<Movimiento> existente = movimientoRepository.findByTransferenciaIdAndTipo(transferenciaId, "DEBITO");
        if (existente.isPresent()) {
            return obtenerCuenta(numeroCuenta);
        }

        Cuenta cuenta = cuentaRepository.findByNumeroCuentaForUpdate(numeroCuenta)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuenta origen no existe: " + numeroCuenta));

        if (!"ACTIVA".equalsIgnoreCase(cuenta.getEstado())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cuenta origen inactiva");
        }
        if (cuenta.getSaldo().compareTo(monto) < 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Fondos insuficientes en cuenta " + numeroCuenta + ". Saldo disponible: " + cuenta.getSaldo());
        }

        cuenta.setSaldo(cuenta.getSaldo().subtract(monto));
        cuentaRepository.save(cuenta);
        movimientoRepository.save(new Movimiento(cuenta.getId(), transferenciaId, "DEBITO", monto));
        return cuenta;
    }

    @Transactional
    public Cuenta acreditar(String transferenciaId, String numeroCuenta, BigDecimal monto,
                            boolean simularFalla, boolean simularTimeout) {
        validarMontoPositivo(monto);

        if (simularTimeout) {
            try {
                Thread.sleep(3500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        if (simularFalla) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falla simulada en abono de cuenta destino");
        }

        Optional<Movimiento> existente = movimientoRepository.findByTransferenciaIdAndTipo(transferenciaId, "ACREDITACION");
        if (existente.isPresent()) {
            return obtenerCuenta(numeroCuenta);
        }

        Cuenta cuenta = cuentaRepository.findByNumeroCuentaForUpdate(numeroCuenta)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuenta destino no existe: " + numeroCuenta));

        if (!"ACTIVA".equalsIgnoreCase(cuenta.getEstado())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cuenta destino inactiva");
        }

        cuenta.setSaldo(cuenta.getSaldo().add(monto));
        cuentaRepository.save(cuenta);
        movimientoRepository.save(new Movimiento(cuenta.getId(), transferenciaId, "ACREDITACION", monto));
        return cuenta;
    }

    @Transactional
    public Cuenta compensar(String transferenciaId, String numeroCuenta, BigDecimal monto) {
        validarMontoPositivo(monto);

        Optional<Movimiento> yaCompensado = movimientoRepository.findByTransferenciaIdAndTipo(transferenciaId, "COMPENSACION");
        if (yaCompensado.isPresent()) {
            return obtenerCuenta(numeroCuenta);
        }

        Optional<Movimiento> debitoPrevio = movimientoRepository.findByTransferenciaIdAndTipo(transferenciaId, "DEBITO");
        if (!debitoPrevio.isPresent()) {
            return obtenerCuenta(numeroCuenta);
        }

        Cuenta cuenta = cuentaRepository.findByNumeroCuentaForUpdate(numeroCuenta)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuenta origen no existe: " + numeroCuenta));

        cuenta.setSaldo(cuenta.getSaldo().add(monto));
        cuentaRepository.save(cuenta);
        movimientoRepository.save(new Movimiento(cuenta.getId(), transferenciaId, "COMPENSACION", monto));
        return cuenta;
    }

    public boolean existeMovimiento(String transferenciaId, String tipo) {
        return movimientoRepository.findByTransferenciaIdAndTipo(transferenciaId, tipo.toUpperCase()).isPresent();
    }

    private void validarMontoPositivo(BigDecimal monto) {
        if (monto == null || monto.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto debe ser mayor a cero");
        }
    }
}