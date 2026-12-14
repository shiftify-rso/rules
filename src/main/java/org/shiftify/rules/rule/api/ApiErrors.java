package org.shiftify.rules.rule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.application.RuleExists;
import org.shiftify.rules.rule.application.RuleNotFound;
import org.shiftify.rules.rule.domain.InvalidRule;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** RFC 9457 problem+json with a {@code code} and, when one input is at fault, its {@code field}. */
@RestControllerAdvice
class ApiErrors {

    @ExceptionHandler(InvalidRule.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ProblemDetail invalid(InvalidRule error) {
        return problem(HttpStatus.BAD_REQUEST, error.field(), error.code(), error.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ProblemDetail malformed() {
        return problem(HttpStatus.BAD_REQUEST, null, "MALFORMED_REQUEST", "The request is not valid JSON of the expected shape.");
    }

    @ExceptionHandler(RuleController.OrganizationRequired.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    ProblemDetail organization(RuntimeException error) {
        return problem(HttpStatus.FORBIDDEN, null, "ORGANIZATION_REQUIRED", error.getMessage());
    }

    @ExceptionHandler(RuleNotFound.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ProblemDetail notFound(RuleNotFound error) {
        return problem(HttpStatus.NOT_FOUND, null, "RULE_NOT_FOUND", error.getMessage());
    }

    @ExceptionHandler(RuleExists.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ProblemDetail exists(RuleExists error) {
        return problem(HttpStatus.CONFLICT, null, "RULE_EXISTS", error.getMessage());
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ProblemDetail storage() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, null, "STORAGE_UNAVAILABLE", "Rule storage is unavailable.");
    }

    static ProblemDetail problem(HttpStatus status, @Nullable String field, String code, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        if (field != null) {
            problem.setProperty("field", field);
        }
        return problem;
    }
}
