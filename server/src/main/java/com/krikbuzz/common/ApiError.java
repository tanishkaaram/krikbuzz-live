package com.krikbuzz.common;

/**
 * Standard JSON payload returned for API errors.
 * Gives the frontend and contract tests a consistent error message field.
 */
public record ApiError(String error) {}
