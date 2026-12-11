package cl.utem.banking.transfer.messaging;

import cl.utem.banking.transfer.model.OutboxEvent;
import cl.utem.banking.transfer.model.Transferencia;
import cl.utem.banking.transfer.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class OutboxSqsS3Worker {

    private static final Logger log = LoggerFactory.getLogger(OutboxSqsS3Worker.class);

    private final OutboxEventRepository outboxEventRepository;
    private final SqsClient sqsClient;
    private final S3Client s3Client;
    private final String queueUrl;
    private final String bucketName;
    private final Set<String> eventosProcesados = ConcurrentHashMap.newKeySet();

    public OutboxSqsS3Worker(OutboxEventRepository outboxEventRepository,
                             @Value("${aws.region}") String region,
                             @Value("${aws.sqs.queue-url}") String queueUrl,
                             @Value("${aws.s3.bucket-name}") String bucketName) {
        this.outboxEventRepository = outboxEventRepository;
        this.queueUrl = queueUrl;
        this.bucketName = bucketName;
        Region awsRegion = Region.of(region);
        this.sqsClient = SqsClient.builder().region(awsRegion).build();
        this.s3Client = S3Client.builder().region(awsRegion).build();
    }

    @Scheduled(fixedDelay = 3000)
    @Transactional
    public void publicarOutboxEnSqs() {
        List<OutboxEvent> pendientes = outboxEventRepository.findByPublicadoFalseOrderByCreatedAtAsc();
        for (OutboxEvent evento : pendientes) {
            try {
                String mensaje = String.format("{\"eventId\":%d,\"eventType\":\"%s\",\"data\":%s}",
                        evento.getId(), evento.getEventType(), evento.getPayload());

                sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(mensaje)
                        .build());

                evento.setPublicado(true);
                outboxEventRepository.save(evento);
                log.info("[OUTBOX -> SQS] Evento id={} tipo={} publicado en cola SQS", evento.getId(), evento.getEventType());
            } catch (Exception e) {
                log.error("[OUTBOX ERROR] Fallo al publicar evento id={} en SQS: {}", evento.getId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 4000)
    public void consumirSqsYRespaldarEnS3() {
        try {
            ReceiveMessageResponse response = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(5)
                    .waitTimeSeconds(1)
                    .build());

            for (Message msg : response.messages()) {
                // Tratamiento de entrega al menos una vez (deduplicación por messageId)
                if (eventosProcesados.add(msg.messageId())) {
                    String keyS3 = "evidencias/sqs-" + Instant.now().toEpochMilli() + "-" + msg.messageId() + ".json";
                    s3Client.putObject(
                            PutObjectRequest.builder()
                                    .bucket(bucketName)
                                    .key(keyS3)
                                    .contentType("application/json")
                                    .build(),
                            RequestBody.fromString(msg.body(), StandardCharsets.UTF_8));
                    log.info("[SQS -> S3] Mensaje consumido y respaldado en s3://{}/{}", bucketName, keyS3);
                }

                sqsClient.deleteMessage(DeleteMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .receiptHandle(msg.receiptHandle())
                        .build());
            }
        } catch (Exception e) {
            log.error("[SQS CONSUMER ERROR] {}", e.getMessage());
        }
    }

    public String subirResumenAuditoria(List<Transferencia> transferencias) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < transferencias.size(); i++) {
            Transferencia t = transferencias.get(i);
            sb.append(String.format("{\"id\":\"%s\",\"origen\":\"%s\",\"destino\":\"%s\",\"monto\":%s,\"estado\":\"%s\"}",
                    t.getId(), t.getCuentaOrigen(), t.getCuentaDestino(), t.getMonto(), t.getEstado()));
            if (i < transferencias.size() - 1) sb.append(",");
        }
        sb.append("]");

        String key = "reportes/auditoria-cloudvalds-" + Instant.now().toEpochMilli() + ".json";
        s3Client.putObject(
                PutObjectRequest.builder().bucket(bucketName).key(key).contentType("application/json").build(),
                RequestBody.fromString(sb.toString(), StandardCharsets.UTF_8));
        return "s3://" + bucketName + "/" + key;
    }
}