package com.shixi.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.integration.BridgeSettings.Channel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

@Service
public class DeliveryWorker {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final BridgeSettings settings;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public DeliveryWorker(JdbcTemplate db, ObjectMapper json, BridgeSettings settings) {
        this.db = db;
        this.json = json;
        this.settings = settings;
    }

    private record Job(long id, String event, String payload, int attempts) {}

    @Scheduled(fixedDelayString = "${bridge.poll-ms:1500}")
    public void dispatch() {
        for (Channel channel : settings.getEndpoints().keySet()) {
            if (Thread.currentThread().isInterrupted()) return;
            dispatchOne(channel);
        }
    }

    public void dispatchOne(Channel channel) {
        var endpoint = settings.getEndpoints().get(channel);
        if (endpoint == null) return;
        // Earlier undelivered changes block only their own document and destination.
        var ready = db.query("""
                SELECT d.id,d.event_id,d.payload,d.attempts FROM delivery_outbox d
                WHERE d.channel=? AND d.state IN ('PENDING','RETRY','SENDING') AND d.available_at<=NOW(3)
                AND NOT EXISTS (SELECT 1 FROM delivery_outbox prev
                    WHERE prev.channel=d.channel AND prev.reference_id=d.reference_id
                      AND prev.id<d.id AND prev.state<>'DELIVERED')
                ORDER BY d.id LIMIT 1
                """, (r,i) -> new Job(r.getLong(1),r.getString(2),r.getString(3),r.getInt(4)),channel.name());
        if (ready.isEmpty()) return;
        Job job = ready.getFirst();
        String lease = UUID.randomUUID().toString();
        int claimed = db.update("""
                UPDATE delivery_outbox SET state='SENDING',lease=?,attempts=attempts+1,
                  available_at=TIMESTAMPADD(SECOND,30,NOW(3))
                WHERE id=? AND attempts=? AND available_at<=NOW(3) AND state IN ('PENDING','RETRY','SENDING')
                """,lease,job.id(),job.attempts());
        if (claimed == 0) return;

        String outcome;
        try {
            var request = HttpRequest.newBuilder(endpoint.url()).timeout(Duration.ofSeconds(4))
                    .header("Content-Type","application/json")
                    .header("Authorization","Bearer " + endpoint.token())
                    .header("Idempotency-Key",job.event())
                    .POST(HttpRequest.BodyPublishers.ofString(job.payload())).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            outcome = "HTTP_" + code;
            if (code >= 200 && code < 300) {
                var ack = json.readTree(response.body());
                if (ack != null && ack.path("accepted").isBoolean() && ack.path("accepted").booleanValue()
                        && job.event().equals(ack.path("eventId").textValue())) {
                    db.update("""
                            UPDATE delivery_outbox SET state='DELIVERED',lease=NULL,payload=NULL,
                              outcome='ACK',delivered_at=UTC_TIMESTAMP(3) WHERE id=? AND lease=?
                            """,job.id(),lease);
                    return;
                }
                outcome = "INVALID_ACK";
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            outcome = "INTERRUPTED";
        } catch (IOException | IllegalArgumentException failed) {
            outcome = "REQUEST_OR_ACK_ERROR";
        }
        db.update("""
                UPDATE delivery_outbox SET state=?,lease=NULL,outcome=?,
                  available_at=TIMESTAMPADD(SECOND,?,NOW(3)) WHERE id=? AND lease=?
                """,job.attempts() >= 4 ? "DEAD" : "RETRY",outcome,5 << Math.min(job.attempts(),4),job.id(),lease);
    }
}
