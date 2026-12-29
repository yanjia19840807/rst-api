package com.cmacgm.gbs.rst.api.timesheet.config;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.quartz.QuartzJobBean;

import com.cmacgm.gbs.rst.api.admin.database.RestoreStore;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncService;

/**
 * Quartz job that runs SharePoint Timesheet sync for one kind.
 */
@DisallowConcurrentExecution
public class TimesheetSyncJob extends QuartzJobBean {

    private static final Logger log = LoggerFactory.getLogger(TimesheetSyncJob.class);

    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        String kind = context.getMergedJobDataMap().getString("kind");
        // A scheduled run has no request, so it gets a number of its own.
        MDC.put(RequestId.MDC_KEY, RequestId.create());
        try {
            ApplicationContext app = (ApplicationContext) context.getScheduler().getContext().get("applicationContext");
            if (app.getBean(RestoreStore.class).running()) {
                log.warn("Timesheet Quartz sync skipped during a database restore: kind={}", kind);
                return;
            }
            TimesheetSyncService syncService = app.getBean(TimesheetSyncService.class);
            CenterSourceService centerSources = app.getBean(CenterSourceService.class);
            log.info("Timesheet Quartz sync starting: kind={}", kind);
            var results = syncService.syncFromSharePoint(
                    kind, false, centerSources.readableCenters(CenterSource.TIMESHEET));
            results.forEach(result -> TimesheetSyncAdminService.noteSynced(centerSources, result));
        } catch (Exception ex) {
            log.error("Timesheet Quartz sync failed: kind={} {}", kind, ex.getMessage(), ex);
            throw new JobExecutionException(ex);
        } finally {
            MDC.remove(RequestId.MDC_KEY);
        }
    }
}
