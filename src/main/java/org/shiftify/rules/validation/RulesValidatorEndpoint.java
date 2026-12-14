package org.shiftify.rules.validation;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;
import org.springframework.web.client.RestClientException;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.ValidateResponse;

@GrpcService
class RulesValidatorEndpoint extends RulesValidatorGrpc.RulesValidatorImplBase {
    private final ScheduleValidationService validation;

    RulesValidatorEndpoint(ScheduleValidationService validation) { this.validation = validation; }

    @Override
    public void validate(ValidateRequest request, StreamObserver<ValidateResponse> responseObserver) {
        try {
            responseObserver.onNext(validation.validate(request));
            responseObserver.onCompleted();
        } catch (io.grpc.StatusRuntimeException failure) {
            responseObserver.onError(failure);
        } catch (RestClientException failure) {
            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Employee availability could not be loaded; validation is incomplete.")
                    .withCause(failure).asRuntimeException());
        } catch (RuntimeException failure) {
            responseObserver.onError(Status.INTERNAL.withDescription("Schedule validation failed.")
                    .withCause(failure).asRuntimeException());
        }
    }
}
