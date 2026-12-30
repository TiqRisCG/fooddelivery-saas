CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Global Platform Ayarları (1. Aşama - Süper Admin)
CREATE TABLE platform_settings (
    id SMALLINT PRIMARY KEY DEFAULT 1,
    default_fee_per_delivery NUMERIC(10,2) NOT NULL DEFAULT 3.00,
    currency VARCHAR(3) NOT NULL DEFAULT 'TRY',
    updated_by UUID,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT single_row CHECK (id = 1)
);

INSERT INTO platform_settings (id, default_fee_per_delivery) VALUES (1, 3.00);

-- 2. Kurye Şirketleri (Tenants)
CREATE TABLE companies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(150) NOT NULL,
    tax_number VARCHAR(50),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED', 'REJECTED')),
    default_lang VARCHAR(2) NOT NULL DEFAULT 'tr' CHECK (default_lang IN ('tr', 'en')),
    -- Şirkete özel hizmet bedeli (NULL ise platform_settings.default_fee_per_delivery kullanılır)
    custom_fee_per_delivery NUMERIC(10,2),
    -- Kurye ödeme periyodu (2. Aşama - Şirket Admin ayarlar)
    courier_pay_cycle VARCHAR(20) NOT NULL DEFAULT 'PER_DELIVERY'
        CHECK (courier_pay_cycle IN ('PER_DELIVERY', 'DAILY', 'WEEKLY', 'MONTHLY')),
    max_couriers INT NOT NULL DEFAULT 50,
    max_restaurants INT NOT NULL DEFAULT 50,
    extension_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Kullanıcılar (4 Rol)
CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID REFERENCES companies(id) ON DELETE CASCADE, -- SUPER_ADMIN için NULL
    role VARCHAR(30) NOT NULL
        CHECK (role IN ('SUPER_ADMIN', 'COMPANY_ADMIN', 'COURIER', 'RESTAURANT')),
    full_name VARCHAR(120) NOT NULL,
    email VARCHAR(150) UNIQUE NOT NULL,
    phone VARCHAR(30),
    password_hash TEXT NOT NULL,
    preferred_lang VARCHAR(2) NOT NULL DEFAULT 'tr' CHECK (preferred_lang IN ('tr', 'en')),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Restoranlar
CREATE TABLE restaurants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    owner_user_id UUID REFERENCES users(id),
    name VARCHAR(150) NOT NULL,
    address TEXT,
    lat DOUBLE PRECISION,
    lng DOUBLE PRECISION,
    is_open BOOLEAN NOT NULL DEFAULT TRUE,
    overflow_mode_enabled BOOLEAN NOT NULL DEFAULT FALSE, -- Yoğunluk / Havuza Aktar anahtarı
    overflow_ready_threshold INT NOT NULL DEFAULT 3,      -- X hazır paket birikince havuz açılabilir
    integration_key_hash TEXT UNIQUE,                     -- X-Integration-Key SHA-256 hash
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Kuryeler
CREATE TABLE couriers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    assignment_mode VARCHAR(25) NOT NULL DEFAULT 'POOL_ONLY'
        CHECK (assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID', 'POOL_ONLY')),
    availability VARCHAR(20) NOT NULL DEFAULT 'OFFLINE'
        CHECK (availability IN ('OFFLINE', 'AVAILABLE', 'BUSY', 'BREAK')),
    -- Kurye bazlı ücret ayarları (Şirket Admin yönetir)
    pay_per_delivery NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    daily_fixed_pay NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    last_lat DOUBLE PRECISION,
    last_lng DOUBLE PRECISION,
    last_seen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 6. Dükkân Kilidi (Kurye sadece atandığı dükkânı görsün)
CREATE TABLE courier_store_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    courier_id UUID NOT NULL REFERENCES couriers(id) ON DELETE CASCADE,
    restaurant_id UUID NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (courier_id, restaurant_id)
);

-- 7. Siparişler
CREATE TABLE orders (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    restaurant_id UUID NOT NULL REFERENCES restaurants(id) ON DELETE CASCADE,
    courier_id UUID REFERENCES couriers(id),
    order_source VARCHAR(30) NOT NULL
        CHECK (order_source IN ('CHROME_EXTENSION', 'MANUAL_PHONE', 'RECEIPT_PHOTO', 'API_WEBHOOK')),
    source_platform VARCHAR(60), -- Trendyol Yemek, Yemeksepeti vb.
    external_order_id VARCHAR(100),
    customer_name VARCHAR(120),
    customer_phone VARCHAR(30),
    full_address TEXT NOT NULL,
    items_summary TEXT,
    subtotal_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    payment_method VARCHAR(25) NOT NULL DEFAULT 'ONLINE'
        CHECK (payment_method IN ('ONLINE', 'CASH', 'CARD_ON_DELIVERY', 'MEAL_CARD')),
    fulfillment_source VARCHAR(25) NOT NULL DEFAULT 'STORE_LOCKED'
        CHECK (fulfillment_source IN ('STORE_LOCKED', 'POOL_OVERFLOW')),
    status VARCHAR(25) NOT NULL DEFAULT 'NEW'
        CHECK (status IN ('NEW', 'ACCEPTED', 'PREPARING', 'READY', 'POOL_PENDING', 'ASSIGNED_FROM_POOL', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    proof_image_url TEXT,
    delivery_note TEXT,
    version INT NOT NULL DEFAULT 0, -- Atomik atama (optimistic locking)
    pooled_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_external_order UNIQUE (company_id, source_platform, external_order_id)
);

-- 8. Dinamik Hizmet Bedeli Snapshot (3 TL -> 5 TL zamda geçmiş bozulmaz)
CREATE TABLE platform_fee_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    order_id UUID NOT NULL UNIQUE REFERENCES orders(id) ON DELETE CASCADE,
    courier_id UUID REFERENCES couriers(id),
    unit_fee_try NUMERIC(10,2) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'BILLABLE'
        CHECK (status IN ('BILLABLE', 'VOIDED', 'INVOICED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 9. Kurye Tahsilat / Kasa Mutabakatı (cash_on_hand)
CREATE TABLE cash_ledger (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    courier_id UUID NOT NULL REFERENCES couriers(id) ON DELETE CASCADE,
    order_id UUID REFERENCES orders(id),
    entry_type VARCHAR(25) NOT NULL
        CHECK (entry_type IN ('COLLECTED_CASH', 'COLLECTED_POS', 'HANDOVER_TO_COMPANY', 'ADJUSTMENT')),
    amount NUMERIC(10,2) NOT NULL,
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 10. Denetim Kaydı (Audit Log)
CREATE TABLE audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    company_id UUID REFERENCES companies(id),
    actor_user_id UUID REFERENCES users(id),
    action VARCHAR(80) NOT NULL, -- FEE_CHANGED, PAY_CYCLE_CHANGED, COMPANY_SUSPENDED vb.
    entity_type VARCHAR(50),
    entity_id UUID,
    details_json JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_orders_company_status ON orders(company_id, status);
CREATE INDEX idx_orders_delivered_at ON orders(company_id, delivered_at);
CREATE INDEX idx_fee_events_company_created ON platform_fee_events(company_id, created_at);