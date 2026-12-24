package com.iam.application;

import com.iam.application.ClientService.Issued;
import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/applications")
@Tag(name = "Applications")
class ApplicationController {

    private final ApplicationService applications;
    private final ClientService clients;
    private final ApplicationQueries queries;

    ApplicationController(ApplicationService applications, ClientService clients, ApplicationQueries queries) {
        this.applications = applications;
        this.clients = clients;
        this.queries = queries;
    }

    record RegisterApplication(
            @NotNull Application.Type type, @NotNull @Valid ApplicationSettings settings) {}

    record UpdateApplication(
            @NotNull @Valid ApplicationSettings settings,
            @NotNull Long version) {}

    record UpdateClient(
            @NotNull @Valid ClientSettings settings,
            @NotNull Long version) {}

    record DefinePermission(
            @NotNull
            @Size(max = 100)
            @Pattern(
                    regexp = "[a-z][a-z0-9_-]*(\\.[a-z0-9_-]+)+",
                    message = "must be dotted lowercase words such as invoices.read")
            String key,

            @NotBlank @Size(max = 255) String description) {}

    /** @param clientSecret present only in the response that created it */
    record ClientCreated(ClientView client, String clientSecret) {}

    @GetMapping
    @RequiresPermission(Permissions.APPLICATIONS_READ)
    PageResponse<ApplicationView> list(
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(required = false) @Pattern(regexp = "ACTIVE|DISABLED") String status,
            @ParameterObject @Valid PageRequest page) {
        return queries.search(search, status, page);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permissions.APPLICATIONS_READ)
    ApplicationView get(@PathVariable UUID id) {
        return queries.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permissions.APPLICATIONS_CREATE)
    ApplicationView register(@Valid @RequestBody RegisterApplication request) {
        return queries.get(applications.register(request.type(), request.settings()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permissions.APPLICATIONS_MANAGE)
    ApplicationView update(@PathVariable UUID id, @Valid @RequestBody UpdateApplication request) {
        applications.update(id, request.settings(), request.version());
        return queries.get(id);
    }

    @PostMapping("/{id}/enable")
    @RequiresPermission(Permissions.APPLICATIONS_MANAGE)
    ApplicationView enable(@PathVariable UUID id) {
        applications.changeStatus(id, Application.Status.ACTIVE);
        return queries.get(id);
    }

    @PostMapping("/{id}/disable")
    @RequiresPermission(Permissions.APPLICATIONS_MANAGE)
    ApplicationView disable(@PathVariable UUID id) {
        applications.changeStatus(id, Application.Status.DISABLED);
        return queries.get(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.APPLICATIONS_MANAGE, stepUp = true)
    void delete(@PathVariable UUID id) {
        applications.delete(id);
    }

    @PostMapping("/{id}/permissions")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permissions.APPLICATIONS_MANAGE)
    void definePermission(@PathVariable UUID id, @Valid @RequestBody DefinePermission request) {
        applications.definePermission(id, request.key(), request.description());
    }

    @DeleteMapping("/{id}/permissions/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permissions.APPLICATIONS_MANAGE)
    void removePermission(@PathVariable UUID id, @PathVariable String key) {
        applications.removePermission(id, key);
    }

    @GetMapping("/{id}/clients")
    @RequiresPermission(Permissions.APPLICATIONS_READ)
    List<ClientView> clients(@PathVariable UUID id) {
        return queries.clients(id);
    }

    @PostMapping("/{id}/clients")
    @RequiresPermission(value = Permissions.APPLICATIONS_MANAGE, stepUp = true)
    ResponseEntity<ClientCreated> createClient(@PathVariable UUID id, @Valid @RequestBody ClientSettings settings) {
        return issued(id, clients.create(id, settings), HttpStatus.CREATED);
    }

    @PutMapping("/{id}/clients/{clientId}")
    @RequiresPermission(value = Permissions.APPLICATIONS_MANAGE, stepUp = true)
    ClientView updateClient(
            @PathVariable UUID id, @PathVariable UUID clientId, @Valid @RequestBody UpdateClient request) {
        clients.update(id, clientId, request.settings(), request.version());
        return queries.client(id, clientId);
    }

    @PostMapping("/{id}/clients/{clientId}/secret")
    @RequiresPermission(value = Permissions.APPLICATIONS_MANAGE, stepUp = true)
    ResponseEntity<ClientCreated> rotateSecret(@PathVariable UUID id, @PathVariable UUID clientId) {
        return issued(id, clients.rotateSecret(id, clientId), HttpStatus.OK);
    }

    @DeleteMapping("/{id}/clients/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.APPLICATIONS_MANAGE, stepUp = true)
    void revokeClient(@PathVariable UUID id, @PathVariable UUID clientId) {
        clients.revoke(id, clientId);
    }

    private ResponseEntity<ClientCreated> issued(UUID applicationId, Issued issued, HttpStatus status) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(new ClientCreated(queries.client(applicationId, issued.id()), issued.secret()));
    }
}
