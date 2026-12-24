package com.cmacgm.gbs.rst.api.workforce;

/**
 * User-facing business wording. Data-source names stay on Source Data screens.
 */
public final class SourceCopy {

    private SourceCopy() {
    }

    public static String agentNotAssigned() {
        return "The Agent is not currently assigned to the Toolkit scope.";
    }

    public static String toolkitOutOfScope() {
        return "The Toolkit is outside the current scope.";
    }

    public static String supervisorScopeNotOwned() {
        return "The requested scope is not owned by the current Supervisor.";
    }

    public static String personNotInSnapshot() {
        return "The selected person is not in the current organization data.";
    }

    public static String positionNotInSnapshot() {
        return "That position is not in the current organization data.";
    }

    public static String currentHcLabel() {
        return "Current Delivery HC";
    }

    public static String syncDateLabel() {
        return "Sync Date";
    }

    public static String alignmentLabel() {
        return "Scope Alignment";
    }
}
