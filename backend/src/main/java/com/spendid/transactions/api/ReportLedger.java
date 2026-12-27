package com.spendid.transactions.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface ReportLedger {
	record Category(String kind, @Nullable UUID id, @Nullable String name, String amount) {}
	List<Category> categories(LocalDate from, LocalDate to);
	Map<String,String> positions();
}
