package co.fumigaplagas.billing.adapter.out;

import co.fumigaplagas.billing.application.port.out.Ports.ContractInfo;
import co.fumigaplagas.billing.application.port.out.Ports.ContractsSource;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * ADR-004/005: billing lee los contratos de customers-service por su API, con la sesion del administrador que genera
 * las facturas (la generacion siempre es una accion del ADMIN). Nunca lee el esquema customers.
 */
public class HttpContractsSource implements ContractsSource {
    private final RestClient http;

    public HttpContractsSource(RestClient.Builder builder, String customersUrl) {
        this.http = builder.baseUrl(customersUrl).requestInterceptor((req, body, exec) -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                String auth = attrs.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
                if (auth != null) req.getHeaders().set(HttpHeaders.AUTHORIZATION, auth);
            }
            return exec.execute(req, body);
        }).build();
    }

    @Override
    public List<ContractInfo> activeContracts() {
        JsonNode list = http.get().uri("/api/v1/customers?status=ACTIVE").retrieve().body(JsonNode.class);
        List<ContractInfo> out = new ArrayList<>();
        if (list == null) return out;
        for (JsonNode summary : list) {
            UUID id = UUID.fromString(summary.path("id").asText());
            JsonNode d = http.get().uri("/api/v1/customers/{id}", id).retrieve().body(JsonNode.class);
            JsonNode contract = d == null ? null : d.path("contract");
            if (contract == null || contract.isNull() || contract.isMissingNode() || !"ACTIVE".equals(contract.path("status").asText())) continue;
            JsonNode nit = d.path("customer").path("nit");
            out.add(new ContractInfo(id, d.path("customer").path("legalName").asText(), nit.isObject() ? nit.path("value").asText() : nit.asText(),
                    d.path("plan").path("name").isMissingNode() ? null : d.path("plan").path("name").asText(null),
                    contract.path("monthlyFeeCop").asLong(), LocalDate.parse(contract.path("startsOn").asText()),
                    LocalDate.parse(contract.path("endsOn").asText())));
        }
        return out;
    }
}
