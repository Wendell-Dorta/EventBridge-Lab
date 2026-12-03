package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.service.AccountLockedException
import com.wendelldorta.eventbridge.service.DuplicateUserException
import com.wendelldorta.eventbridge.service.InvalidCredentialsException
import com.wendelldorta.eventbridge.service.OrderNotFoundException
import com.wendelldorta.eventbridge.service.OutboxEventNotFoundException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.net.URI

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(OrderNotFoundException::class, OutboxEventNotFoundException::class)
    fun handleNotFound(ex: RuntimeException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.message ?: "Resource not found")
        problem.title = "Resource Not Found"
        problem.type = URI.create("https://eventbridge.local/errors/not-found")
        return problem
    }

    @ExceptionHandler(InvalidCredentialsException::class)
    fun handleInvalidCredentials(ex: InvalidCredentialsException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.message ?: "Invalid credentials")
        problem.title = "Unauthorized"
        problem.type = URI.create("https://eventbridge.local/errors/unauthorized")
        return problem
    }

    @ExceptionHandler(AccountLockedException::class)
    fun handleAccountLocked(ex: AccountLockedException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.LOCKED, ex.message ?: "Account locked")
        problem.title = "Account Locked"
        problem.type = URI.create("https://eventbridge.local/errors/account-locked")
        return problem
    }

    @ExceptionHandler(DuplicateUserException::class, IllegalStateException::class)
    fun handleConflict(ex: RuntimeException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.message ?: "Conflict")
        problem.title = "Conflict"
        problem.type = URI.create("https://eventbridge.local/errors/conflict")
        return problem
    }

    @ExceptionHandler(AccessDeniedException::class)
    fun handleAccessDenied(ex: AccessDeniedException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.message ?: "Access denied")
        problem.title = "Forbidden"
        problem.type = URI.create("https://eventbridge.local/errors/forbidden")
        return problem
    }

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidationErrors(ex: MethodArgumentNotValidException): ProblemDetail {
        val problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Request validation failed")
        problem.title = "Validation Error"
        problem.type = URI.create("https://eventbridge.local/errors/validation")
        val errors = ex.bindingResult.fieldErrors.associate { it.field to (it.defaultMessage ?: "invalid") }
        problem.setProperty("errors", errors)
        return problem
    }
}
