package cl.utem.banking.transfer.repository;

import cl.utem.banking.transfer.model.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
    List<OutboxEvent> findByPublicadoFalseOrderByCreatedAtAsc();
}