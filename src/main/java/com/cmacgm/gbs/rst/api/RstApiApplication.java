package com.cmacgm.gbs.rst.api;

import com.cmacgm.gbs.rst.api.admin.database.DatabaseProperties;
import com.cmacgm.gbs.rst.api.country.CountryProperties;
import com.cmacgm.gbs.rst.api.forecast.ForecastProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphProperties;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.process.ProcessProperties;
import com.cmacgm.gbs.rst.api.security.dev.DevIdentityProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSyncProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({
		CountryProperties.class,
		ForecastProperties.class,
		MicrosoftGraphProperties.class,
		TimesheetSharePointProperties.class,
		ProcessProperties.class,
		TimesheetSyncProperties.class,
		MailProperties.class,
		DevIdentityProperties.class,
		DatabaseProperties.class
})
public class RstApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(RstApiApplication.class, args);
	}

}
