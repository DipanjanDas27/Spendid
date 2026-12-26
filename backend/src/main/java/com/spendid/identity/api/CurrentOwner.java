package com.spendid.identity.api;

import java.time.LocalDate;
import java.util.UUID;

/** Returns the active owner for this request or denies access. Never supplied by an API caller. */
public interface CurrentOwner {
	UUID requireId();

	LocalDate today();
}
