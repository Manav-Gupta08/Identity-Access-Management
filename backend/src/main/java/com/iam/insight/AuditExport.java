package com.iam.insight;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** Streams the audit log as CSV or as one JSON object per line. */
@Service
class AuditExport {

    /** Bounds the time one request can hold a database connection. */
    static final int MAX_ROWS = 100_000;

    private static final String HEADER =
            "id,occurred_at,category,type,result,severity,actor_type,actor_id,actor,target_type,target_id,target,"
                    + "ip_address,user_agent,correlation_id,metadata\r\n";

    private final EventQueries events;
    private final AuditService audit;
    private final JsonMapper json;

    AuditExport(EventQueries events, AuditService audit, JsonMapper json) {
        this.events = events;
        this.audit = audit;
        this.json = json;
    }

    enum Format {
        CSV("text/csv;charset=UTF-8", "csv"),
        JSON("application/x-ndjson", "ndjson");

        private final String mediaType;
        private final String extension;

        Format(String mediaType, String extension) {
            this.mediaType = mediaType;
            this.extension = extension;
        }

        String mediaType() {
            return mediaType;
        }

        String fileName() {
            return "audit-log." + extension;
        }
    }

    /** Recorded first: an export that fails halfway has still disclosed data. */
    void write(EventFilter filter, Format format, Writer out) throws IOException {
        audit.recordIndependently(AuditEvent.of(AuditEventType.AUDIT_EXPORTED).with("format", format.name()));
        if (format == Format.CSV) {
            out.write(HEADER);
        }
        try {
            events.export(filter, MAX_ROWS, event -> writeRow(event, format, out));
        } catch (UncheckedIOException ex) {
            throw ex.getCause();
        }
        out.flush();
    }

    private void writeRow(AuditEventView event, Format format, Writer out) {
        try {
            out.write(format == Format.CSV ? csv(event) : json.writeValueAsString(event) + "\n");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private String csv(AuditEventView event) {
        return Arrays.asList(
                        event.id(),
                        event.occurredAt(),
                        event.category(),
                        event.type(),
                        event.result(),
                        event.severity(),
                        event.actorType(),
                        event.actorId(),
                        event.actor(),
                        event.targetType(),
                        event.targetId(),
                        event.target(),
                        event.ipAddress(),
                        event.userAgent(),
                        event.correlationId(),
                        json.writeValueAsString(event.metadata()))
                .stream()
                .map(AuditExport::cell)
                .collect(Collectors.joining(",", "", "\r\n"));
    }

    /**
     * Quotes every cell. Names and user agents are chosen by other people, so a cell a spreadsheet would run as a
     * formula gets an apostrophe in front, which makes it plain text.
     */
    static String cell(Object value) {
        if (value == null) {
            return "";
        }
        String text = value.toString();
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }
}
