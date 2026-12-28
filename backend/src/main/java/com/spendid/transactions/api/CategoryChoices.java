package com.spendid.transactions.api;

import java.util.List;
import java.util.UUID;

public interface CategoryChoices {
	record Choice(UUID id, String name) {}
	List<Choice> active(ManualPosting.Kind kind);
}
