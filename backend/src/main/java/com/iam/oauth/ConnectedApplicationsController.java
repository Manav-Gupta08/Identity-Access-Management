package com.iam.oauth;

import com.iam.authorization.SelfService;
import com.iam.oauth.ConnectedApplications.ConnectedApplication;
import com.iam.oauth.ConnectedApplications.ConsentRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "My account")
class ConnectedApplicationsController {

    private final ConnectedApplications applications;

    ConnectedApplicationsController(ConnectedApplications applications) {
        this.applications = applications;
    }

    @GetMapping("/applications")
    @SelfService
    List<ConnectedApplication> list() {
        return applications.list();
    }

    @DeleteMapping("/applications/{id}/consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService
    void disconnect(@PathVariable UUID id) {
        applications.disconnect(id);
    }

    @GetMapping("/consent-request")
    @SelfService
    ConsentRequest consentRequest(
            @RequestParam @Size(max = 64) String clientId, @RequestParam @Size(max = 2000) String scope) {
        return applications.describe(clientId, Arrays.asList(scope.split(" ")));
    }
}
