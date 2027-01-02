package com.deviceops.config;

import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.Rule;
import com.deviceops.model.entity.User;
import com.deviceops.model.enums.*;
import com.deviceops.repository.DeviceRepository;
import com.deviceops.repository.RuleRepository;
import com.deviceops.repository.UserRepository;
import com.deviceops.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final DeviceRepository deviceRepository;
    private final RuleRepository ruleRepository;
    private final AuthService authService;
    private final boolean seedDemoData;

    public DataInitializer(
        UserRepository userRepository,
        DeviceRepository deviceRepository,
        RuleRepository ruleRepository,
        AuthService authService,
        @Value("${app.seed.demo-data:true}") boolean seedDemoData
    ) {
        this.userRepository = userRepository;
        this.deviceRepository = deviceRepository;
        this.ruleRepository = ruleRepository;
        this.authService = authService;
        this.seedDemoData = seedDemoData;
    }

    @Override
    public void run(String... args) {
        if (!seedDemoData) {
            return;
        }
        seedUsers();
        seedDevices();
        seedRules();
    }

    private void seedUsers() {
        if (!userRepository.existsByUsernameIgnoreCase("admin")) {
            User admin = new User();
            admin.setUsername("admin");
            admin.setEmail("admin@deviceops.io");
            admin.setFullName("Alex Morgan");
            admin.setPasswordHash(authService.encodePassword("admin123"));
            admin.setRole(UserRole.ADMIN);
            admin.setActive(true);
            userRepository.save(admin);
            log.info("Seeded default admin account: admin / admin123");
        }
        if (!userRepository.existsByUsernameIgnoreCase("operator")) {
            User op = new User();
            op.setUsername("operator");
            op.setEmail("operator@deviceops.io");
            op.setFullName("Priya Nair");
            op.setPasswordHash(authService.encodePassword("operator123"));
            op.setRole(UserRole.OPERATOR);
            op.setActive(true);
            userRepository.save(op);
            log.info("Seeded default operator account: operator / operator123");
        }
    }

    private void seedDevices() {
        if (deviceRepository.count() > 0) {
            return;
        }
        Instant now = Instant.now();
        List<Device> devices = List.of(
            buildDevice("DEV-101", "Hydraulic Press A1", "Plant A - Bay 1", "Hydraulic Press", "v2.4.1", now),
            buildDevice("DEV-102", "CNC Milling Unit B2", "Plant A - Bay 3", "CNC Machine", "v2.1.0", now),
            buildDevice("DEV-103", "Boiler Furnace C1", "Plant B - Thermal Hall", "Industrial Boiler", "v3.0.2", now),
            buildDevice("DEV-104", "Cold Storage Compressor", "Warehouse North", "HVAC Compressor", "v1.9.5", now),
            buildDevice("DEV-105", "Robotic Welding Arm R4", "Plant B - Assembly Line 2", "Welding Robot", "v4.1.0", now),
            buildDevice("DEV-106", "Packaging Conveyor P6", "Distribution Hub East", "Conveyor Controller", "v2.3.0", now)
        );
        deviceRepository.saveAll(devices);
        log.info("Seeded {} industrial devices", devices.size());
    }

    private Device buildDevice(String id, String name, String location, String type, String fw, Instant now) {
        Device d = new Device();
        d.setDeviceId(id);
        d.setDeviceName(name);
        d.setLocation(location);
        d.setDeviceType(type);
        d.setFirmwareVersion(fw);
        d.setStatus(DeviceStatus.OFFLINE);
        d.setOfflineSince(null);
        d.setOfflineIncidentRaised(false);
        return d;
    }

    private void seedRules() {
        if (ruleRepository.count() > 0) {
            return;
        }
        Rule highTemp = new Rule();
        highTemp.setName("High Temperature Warning");
        highTemp.setDescription("Triggers an incident whenever a device reports temperature above 80°C.");
        highTemp.setRuleType(RuleType.TEMPERATURE_THRESHOLD);
        highTemp.setOperator(RuleOperator.GT);
        highTemp.setThresholdValue(80.0);
        highTemp.setSeverity(Severity.HIGH);
        highTemp.setEnabled(true);

        Rule criticalTemp = new Rule();
        criticalTemp.setName("Critical Overheat Alert");
        criticalTemp.setDescription("Escalates to CRITICAL when temperature exceeds 95°C.");
        criticalTemp.setRuleType(RuleType.TEMPERATURE_THRESHOLD);
        criticalTemp.setOperator(RuleOperator.GT);
        criticalTemp.setThresholdValue(95.0);
        criticalTemp.setSeverity(Severity.CRITICAL);
        criticalTemp.setEnabled(true);

        Rule offlineRule = new Rule();
        offlineRule.setName("Device Offline > 5 Minutes");
        offlineRule.setDescription("Triggers an incident when a device remains unreachable for more than 5 minutes.");
        offlineRule.setRuleType(RuleType.OFFLINE_DURATION);
        offlineRule.setOperator(RuleOperator.GTE);
        offlineRule.setThresholdValue(5.0);
        offlineRule.setSeverity(Severity.MEDIUM);
        offlineRule.setEnabled(true);

        Rule errorRule = new Rule();
        errorRule.setName("Device Error Event");
        errorRule.setDescription("Automatically opens a HIGH severity incident when any device emits an ERROR event.");
        errorRule.setRuleType(RuleType.ERROR_EVENT);
        errorRule.setOperator(RuleOperator.EQ);
        errorRule.setSeverity(Severity.HIGH);
        errorRule.setEnabled(true);

        ruleRepository.saveAll(List.of(highTemp, criticalTemp, offlineRule, errorRule));
        log.info("Seeded 4 default alerting rules");
    }
}
