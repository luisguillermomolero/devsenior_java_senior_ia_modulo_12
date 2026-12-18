 BEGIN;
 INSERT INTO customers(name)
 SELECT 'Cliente ' || LPAD(n::TEXT, 2, '0') FROM generate_series(1, 19) n
 ON CONFLICT (name) DO NOTHING;

 INSERT INTO orders(order_number, customer_id, total_cents, status)
 SELECT 'PED-' || LPAD(n::TEXT, 5, '0'), r.id,
1500 + n * 379 % 24389, (ARRAY['PAID', 'PENDING', 'CANCELLED'])[1 + (n - 1) % 3]
 FROM generate_series(1, 90) n
 JOIN customers r ON r.name = 'Cliente ' || LPAD(((n * 5) % 19 + 1)::TEXT, 2, '0')
 ORDER BY n
 ON CONFLICT (order_number) DO NOTHING;
 ANALYZE customers;
 ANALYZE orders;
 COMMIT;
