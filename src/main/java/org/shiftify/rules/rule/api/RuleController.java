package org.shiftify.rules.rule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.application.RuleService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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

import java.util.List;
import java.util.UUID;

/** Rule CRUD: admins write, admins and managers read (see RulesSecurity). */
@RestController
@RequestMapping("/v1/rules")
class RuleController {
    private final RuleService rules;

    RuleController(RuleService rules) {
        this.rules = rules;
    }

    @GetMapping
    List<RuleResponse> list(@AuthenticationPrincipal Jwt token,
                            @RequestParam(name = "department_id", required = false) @Nullable UUID departmentId) {
        return rules.list(org(token), departmentId).stream().map(RuleResponse::of).toList();
    }

    /** What applies when the organization has no rule of a type: the built-in defaults. */
    @GetMapping("/defaults")
    List<RuleResponse> defaults(@AuthenticationPrincipal Jwt token) {
        org(token);
        return rules.defaults().stream().map(RuleResponse::of).toList();
    }

    @GetMapping("/{id}")
    RuleResponse get(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return RuleResponse.of(rules.get(org(token), id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RuleResponse create(@AuthenticationPrincipal Jwt token, @RequestBody RuleRequest request) {
        return RuleResponse.of(rules.create(org(token), request.toRule()));
    }

    @PutMapping("/{id}")
    RuleResponse replace(@AuthenticationPrincipal Jwt token, @PathVariable UUID id, @RequestBody RuleRequest request) {
        return RuleResponse.of(rules.replace(org(token), id, request.toRule()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        rules.delete(org(token), id);
    }

    private static UUID org(Jwt token) {
        return Organization.of(token).orElseThrow(OrganizationRequired::new);
    }

    static final class OrganizationRequired extends RuntimeException {
        OrganizationRequired() {
            super("The access token must carry the caller's organization as a uuid org_id claim.");
        }
    }
}
