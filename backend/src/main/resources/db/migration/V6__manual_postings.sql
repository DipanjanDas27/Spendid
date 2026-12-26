ALTER TABLE financial_transactions ADD COLUMN payee_id uuid,
    ADD FOREIGN KEY (user_id, payee_id) REFERENCES payees(user_id, id);

ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN (
        'CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY','CREATE_PAYEE','UPDATE_PAYEE',
        'POST_TRANSACTION'
    ));
