package com.cmacgm.gbs.rst.api.system.application;

import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

/**
 * Short reason shown on the System page. The full error goes to the log.
 */
final class FailureText {

    private static final Pattern HTTP_STATUS = Pattern.compile("\\(HTTP (\\d{3})\\)");

    private FailureText() {
    }

    static String of(Throwable failure) {
        if (failure instanceof SQLException) {
            return "The database could not be reached.";
        }
        if (!(failure instanceof ApiException api)) {
            return "The check failed.";
        }
        return switch (api.code()) {
            case "graph-not-configured" -> "Microsoft Graph credentials are missing.";
            case "graph-unreachable" -> "Microsoft Graph could not be reached or rejected the sign-in.";
            case "graph-request-failed" -> graphStatus(api.getMessage());
            default -> api.getMessage();
        };
    }

    private static String graphStatus(String detail) {
        Matcher matcher = HTTP_STATUS.matcher(detail == null ? "" : detail);
        if (!matcher.find()) {
            return "Microsoft Graph rejected the request.";
        }
        String status = matcher.group(1);
        return switch (status) {
            case "401", "403" -> "Access was refused (HTTP " + status + ").";
            case "404" -> "Not found (HTTP 404).";
            default -> "Microsoft Graph rejected the request (HTTP " + status + ").";
        };
    }
}
