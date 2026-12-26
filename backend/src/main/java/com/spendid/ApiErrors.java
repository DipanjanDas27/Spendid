package com.spendid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Render MVC validation and status errors as problem details without a protected /error redirect. */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {
	private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

	@ExceptionHandler({DataAccessException.class, TransactionException.class})
	ProblemDetail persistenceFailure(RuntimeException failure) {
		// Database exception messages can contain entire financial rows.
		LOG.error("Database operation failed ({})", failure.getClass().getSimpleName());
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"The database operation could not be completed.");
	}
}
