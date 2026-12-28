package com.spendid;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import java.util.List;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;

class ModuleBoundaryTests {

	private static final List<String> MODULES = List.of("identity", "accounts", "transactions",
			"sharedevents", "lending", "virtualfunds", "imports", "reporting", "operations", "assistant");

	private static final JavaClasses PRODUCTION = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("com.spendid");

	@Test
	void modulesExposeOnlyTheirApiPackage() {
		for (String module : MODULES) {
			String root = "com.spendid." + module;
			classes().that().resideInAPackage(root + "..")
					.and().resideOutsideOfPackage(root + ".api..")
					.should().onlyHaveDependentClassesThat().resideInAPackage(root + "..")
					.check(PRODUCTION);
		}
	}

	@Test
	void repositoriesStayInternal() {
		classes().that().areAssignableTo(Repository.class)
				.should().resideOutsideOfPackage("..api..")
				.allowEmptyShould(true)
				.check(PRODUCTION);
	}

	@Test
	void modulesHaveNoDependencyCycles() {
		slices().matching("com.spendid.(*)..").should().beFreeOfCycles().check(PRODUCTION);
	}
}
