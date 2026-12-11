package cl.utem.banking.account.repository;

import cl.utem.banking.account.model.Movimiento;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MovimientoRepository extends JpaRepository<Movimiento, Long> {
    Optional<Movimiento> findByTransferenciaIdAndTipo(String transferenciaId, String tipo);
    List<Movimiento> findByCuentaIdOrderByFechaDesc(Long cuentaId);
}