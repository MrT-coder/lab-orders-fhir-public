-- An order imported from OpenMRS keeps the OpenMRS id of the order group (the encounter), so the same OpenMRS order
-- cannot be imported twice by one doctor. NULL for every order that did not come from OpenMRS.
ALTER TABLE orders ADD COLUMN openmrs_order_id text;

CREATE UNIQUE INDEX orders_openmrs_import_idx ON orders (doctor_id, openmrs_order_id)
  WHERE openmrs_order_id IS NOT NULL;
