package com.cmacgm.gbs.rst.api.admin.database;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceDataImportService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Source syncs on this server. One that is already writing would continue in the restored tables.
 */
@Component
public class RunningSyncs {

    private final Scheduler scheduler;
    private final TimesheetSyncAdminService timesheets;
    private final SourceDataImportService sources;

    /**
     * @param scheduler Daily and Monthly jobs
     * @param timesheets manual Timesheet sync
     * @param sources manual MyHR and SKPI sync
     */
    public RunningSyncs(Scheduler scheduler, TimesheetSyncAdminService timesheets, SourceDataImportService sources) {
        this.scheduler = scheduler;
        this.timesheets = timesheets;
        this.sources = sources;
    }

    /**
     * @param admin signed-in admin
     */
    public void requireIdle(RstPrincipal admin) {
        boolean scheduled;
        try {
            scheduled = !scheduler.getCurrentlyExecutingJobs().isEmpty();
        } catch (SchedulerException exception) {
            throw new IllegalStateException("Scheduled jobs could not be read", exception);
        }
        if (scheduled
                || timesheets.sharePointSyncStatus(admin).running()
                || sources.sharePointSyncStatus().running()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "source-sync-running",
                    "A SharePoint sync is running. Wait for it to finish, then restore.");
        }
    }
}
