package cl.utem.banking.transfer.repository;

import cl.utem.banking.transfer.model.Transferencia;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TransferenciaRepository extends JpaRepository<Transferencia, String> {
    Optional<Transferencia> findByIdempotencyKey(String idempotencyKey);
    List<Transferencia> findAllByOrderByCreatedAtDesc();
}