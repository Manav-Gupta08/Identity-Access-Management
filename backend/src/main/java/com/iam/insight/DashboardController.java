package com.iam.insight;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.common.security.CurrentAccess;
import com.iam.insight.DashboardQueries.Overview;
import com.iam.insight.DashboardQueries.Security;
import com.iam.insight.DashboardQueries.Window;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboards")
class DashboardController {

    private final DashboardQueries queries;

    DashboardController(DashboardQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    @RequiresPermission(Permissions.ORGANIZATION_READ)
    Overview overview() {
        return queries.overview(CurrentAccess.require().has(Permissions.AUDIT_READ));
    }

    @GetMapping("/security")
    @RequiresPermission(Permissions.AUDIT_READ)
    Security security(@RequestParam(defaultValue = "WEEK") Window window) {
        return queries.security(window);
    }
}
