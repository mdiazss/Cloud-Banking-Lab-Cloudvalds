package cl.utem.banking.account.model;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "movimientos", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mov_tx_tipo", columnNames = {"transferencia_id", "tipo"})
})
public class Movimiento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cuenta_id", nullable = false)
    private Long cuentaId;

    @Column(name = "transferencia_id", nullable = false, length = 64)
    private String transferenciaId;

    @Column(nullable = false, length = 20)
    private String tipo;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal monto;

    @Column(insertable = false, updatable = false)
    private LocalDateTime fecha;

    public Movimiento() {}

    public Movimiento(Long cuentaId, String transferenciaId, String tipo, BigDecimal monto) {
        this.cuentaId = cuentaId;
        this.transferenciaId = transferenciaId;
        this.tipo = tipo;
        this.monto = monto;
    }

    public Long getId() { return id; }
    public Long getCuentaId() { return cuentaId; }
    public String getTransferenciaId() { return transferenciaId; }
    public String getTipo() { return tipo; }
    public BigDecimal getMonto() { return monto; }
    public LocalDateTime getFecha() { return fecha; }
}