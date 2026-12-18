package com.catalystradar

import org.springframework.boot.SpringApplication
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling
import kotlin.system.exitProcess

@EnableScheduling
@SpringBootApplication
class CatalystRadarApplication

fun main(args: Array<String>) {
	val context = runApplication<CatalystRadarApplication>(*args)
	// Batch mode (catalyst.batch.enabled=true): BatchRunner has already run one cycle; exit with its code.
	if (context.environment.getProperty("catalyst.batch.enabled") == "true") {
		exitProcess(SpringApplication.exit(context))
	}
}
