package com.campusflow;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packagesOf = CampusflowApp.class, importOptions = DoNotIncludeTests.class)
class TechnicalStructureTest {

    // prettier-ignore
    @ArchTest
    static final ArchRule respectsTechnicalArchitectureLayers = layeredArchitecture()
        .consideringAllDependencies()
        .layer("Config").definedBy("..config..")
        .layer("Web").definedBy("..web..")
        .optionalLayer("Service").definedBy("..service..")
        .layer("Access").definedBy("..access..")
        .layer("Notification").definedBy("..notification..")
        .layer("Security").definedBy("..security..")
        .optionalLayer("Persistence").definedBy("..repository..")
        .layer("Domain").definedBy("..domain..")
        .layer("Account").definedBy("..account..")
        .layer("Team").definedBy("..team..")
        .layer("Project").definedBy("..project..")
        .optionalLayer("Task").definedBy("..task..")
        .optionalLayer("Milestone").definedBy("..milestone..")
        .optionalLayer("Discussion").definedBy("..discussion..")
        .optionalLayer("Attachment").definedBy("..attachment..")
        .layer("Dashboard").definedBy("..dashboard..")
        .layer("Analytics").definedBy("..analytics..")
        .layer("Assistant").definedBy("..assistant..")
        .layer("Showcase").definedBy("..showcase..")
        .layer("Calendar").definedBy("..calendar..")

        .whereLayer("Config").mayNotBeAccessedByAnyLayer()
        .whereLayer("Web").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Service").mayOnlyBeAccessedByLayers("Web", "Config")
        .whereLayer("Access").mayOnlyBeAccessedByLayers("Web", "Service", "Security", "Config", "Notification", "Account", "Team", "Project", "Task", "Milestone", "Discussion", "Attachment", "Dashboard", "Analytics", "Assistant", "Showcase", "Calendar")
        .whereLayer("Notification").mayOnlyBeAccessedByLayers("Web", "Service", "Config", "Project", "Task", "Discussion", "Team", "Account", "Calendar")
        .whereLayer("Security").mayOnlyBeAccessedByLayers("Config", "Service", "Web", "Account")
        .whereLayer("Persistence").mayOnlyBeAccessedByLayers("Service", "Security", "Web", "Config", "Access", "Notification", "Account", "Team", "Task", "Milestone", "Assistant", "Calendar")
        .whereLayer("Domain").mayOnlyBeAccessedByLayers("Persistence", "Service", "Security", "Web", "Config", "Access", "Notification", "Account", "Team", "Project", "Task", "Milestone", "Discussion", "Attachment", "Dashboard", "Analytics", "Assistant", "Showcase", "Calendar")
        .whereLayer("Account").mayOnlyBeAccessedByLayers("Config", "Team", "Project", "Task", "Milestone", "Discussion", "Attachment", "Notification", "Dashboard", "Analytics", "Assistant", "Showcase", "Calendar")
        .whereLayer("Team").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Project").mayOnlyBeAccessedByLayers("Config", "Task", "Milestone", "Team", "Discussion", "Attachment", "Dashboard", "Calendar")
        .whereLayer("Task").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Milestone").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Dashboard").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Analytics").mayOnlyBeAccessedByLayers("Config", "Assistant")
        .whereLayer("Assistant").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Showcase").mayNotBeAccessedByAnyLayer()
        .whereLayer("Calendar").mayOnlyBeAccessedByLayers("Config")

        .ignoreDependency(belongToAnyOf(CampusflowApp.class), alwaysTrue())
        .ignoreDependency(alwaysTrue(), belongToAnyOf(
            com.campusflow.config.Constants.class,
            com.campusflow.config.ApplicationProperties.class
        ));
}
