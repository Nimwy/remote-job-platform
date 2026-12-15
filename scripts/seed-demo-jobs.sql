-- Seed ~20 job public giả vào job_service để test chatbot.
-- Chỉ xoá các job có slug bắt đầu bằng "demo-"; không đụng dữ liệu khác.
-- Chạy: ./scripts/seed-demo-jobs.sh

BEGIN;

INSERT INTO categories (name, slug, sort_order, is_active) VALUES
('Backend', 'backend', 10, true),
('Frontend', 'frontend', 20, true),
('Fullstack', 'fullstack', 30, true),
('DevOps', 'devops', 40, true),
('Cloud', 'cloud', 50, true),
('Mobile', 'mobile', 60, true),
('Data & AI', 'data-ai', 70, true),
('QA', 'qa', 80, true),
('Security', 'security', 90, true),
('Product & Design', 'product-design', 100, true)
ON CONFLICT (slug) DO UPDATE
SET name = EXCLUDED.name, sort_order = EXCLUDED.sort_order, is_active = true;

INSERT INTO tags (name, slug, is_active) VALUES
('Java', 'java', true),
('Spring Boot', 'spring-boot', true),
('PostgreSQL', 'postgresql', true),
('Microservices', 'microservices', true),
('Docker', 'docker', true),
('React', 'react', true),
('TypeScript', 'typescript', true),
('Next.js', 'nextjs', true),
('Node.js', 'nodejs', true),
('Python', 'python', true),
('Django', 'django', true),
('Kubernetes', 'kubernetes', true),
('AWS', 'aws', true),
('Terraform', 'terraform', true),
('Linux', 'linux', true),
('CI/CD', 'ci-cd', true),
('Testing', 'testing', true),
('Playwright', 'playwright', true),
('Selenium', 'selenium', true),
('Flutter', 'flutter', true),
('Dart', 'dart', true),
('Kotlin', 'kotlin', true),
('Android', 'android', true),
('Kafka', 'kafka', true),
('Airflow', 'airflow', true),
('AI', 'ai', true),
('LLM', 'llm', true),
('PyTorch', 'pytorch', true),
('Security', 'security', true),
('Design', 'design', true),
('Figma', 'figma', true),
('Agile', 'agile', true),
('English', 'english', true),
('Go', 'go', true),
('C#', 'csharp', true),
('.NET', 'dotnet', true),
('GraphQL', 'graphql', true),
('Redis', 'redis', true),
('Monitoring', 'monitoring', true)
ON CONFLICT (slug) DO UPDATE
SET name = EXCLUDED.name, is_active = true;

INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) VALUES
(9001, 'TechNova', 'ACTIVE', 1, now()),
(9002, 'CloudMinds', 'ACTIVE', 1, now()),
(9003, 'DataForge', 'ACTIVE', 1, now())
ON CONFLICT (hr_user_id) DO UPDATE
SET company_name = EXCLUDED.company_name, account_status = 'ACTIVE', synced_at = now();

INSERT INTO hr_profile_contacts (hr_user_id, channel, value) VALUES
(9001, 'email', 'hr@technova.dev'),
(9001, 'telegram', '@technova_hr'),
(9002, 'email', 'jobs@cloudminds.dev'),
(9002, 'linkedin', 'cloudminds'),
(9003, 'email', 'talent@dataforge.dev'),
(9003, 'phone', '0909000111')
ON CONFLICT (hr_user_id, channel) DO UPDATE SET value = EXCLUDED.value;

DELETE FROM jobs WHERE slug LIKE 'demo-%';

WITH demo_jobs (
    slug, hr_user_id, category_slug, title, job_type, location, timezone,
    salary_min, salary_max, currency, description, requirements, views, valid_days
) AS (
    VALUES
    ('demo-senior-java-backend', 9001, 'backend', 'Senior Java Backend Engineer', 'fulltime', 'Ho Chi Minh', 'UTC+7',
     2500, 4000, 'USD',
     'Thiết kế và phát triển hệ thống backend Java cho nền tảng tuyển dụng remote. Làm việc với Spring Boot, PostgreSQL, microservices và Docker. Đội ngũ remote, họp hằng ngày bằng tiếng Anh.',
     '5+ năm Java, Spring Boot, PostgreSQL; kinh nghiệm microservices, Docker; tiếng Anh giao tiếp tốt.',
     320, 45),
    ('demo-java-spring-boot-developer', 9001, 'backend', 'Java Spring Boot Developer', 'fulltime', 'Remote', 'UTC+7',
     1800, 2800, 'USD',
     'Phát triển REST API và dịch vụ backend bằng Java Spring Boot. Tối ưu truy vấn PostgreSQL và viết test tự động. Làm việc hoàn toàn remote.',
     '3+ năm Java, Spring Boot, PostgreSQL; biết Docker; quen với Git và CI/CD.',
     210, 30),
    ('demo-react-frontend-engineer', 9002, 'frontend', 'React Frontend Engineer', 'fulltime', 'Ha Noi', 'UTC+7',
     1500, 2500, 'USD',
     'Xây dựng giao diện web bằng React, TypeScript và Next.js cho sản phẩm tuyển dụng remote. Tối ưu hiệu năng và trải nghiệm người dùng.',
     '3+ năm React, TypeScript, Next.js; hiểu responsive và accessibility; tiếng Anh đọc tài liệu tốt.',
     280, 40),
    ('demo-frontend-typescript-developer', 9002, 'frontend', 'Frontend TypeScript Developer', 'contract', 'Remote', 'UTC+8',
     1200, 2000, 'SGD',
     'Phát triển module dashboard bằng React và TypeScript. Làm việc theo hợp đồng 6 tháng, có thể gia hạn. Remote toàn thời gian.',
     '2+ năm React, TypeScript; kinh nghiệm REST API và Git; giao tiếp tiếng Anh.',
     145, 25),
    ('demo-fullstack-nodejs-engineer', 9001, 'fullstack', 'Fullstack Node.js Engineer', 'fulltime', 'Da Nang', 'UTC+7',
     2000, 3200, 'USD',
     'Phát triển cả frontend React và backend Node.js, thiết kế API, làm việc với PostgreSQL và Redis. Sản phẩm phục vụ thị trường Việt Nam.',
     '3+ năm Node.js, React, TypeScript, PostgreSQL; biết Docker; có kinh nghiệm triển khai production.',
     190, 35),
    ('demo-python-backend-developer', 9003, 'backend', 'Python Backend Developer', 'fulltime', 'Remote', 'UTC+7',
     1600, 2600, 'USD',
     'Xây dựng dịch vụ dữ liệu bằng Python, Django và PostgreSQL. Thiết kế API nội bộ, xử lý job theo lịch và tối ưu hiệu năng.',
     '3+ năm Python, Django, PostgreSQL; quen Linux và Docker; tiếng Anh cơ bản.',
     175, 50),
    ('demo-devops-engineer', 9002, 'devops', 'DevOps Engineer', 'fulltime', 'Remote', 'UTC+7',
     2200, 3500, 'USD',
     'Quản lý hạ tầng Kubernetes, viết pipeline CI/CD, tự động hoá bằng Terraform trên AWS. Đảm bảo hệ thống ổn định cho các dịch vụ remote.',
     '3+ năm Docker, Kubernetes, AWS, Terraform, Linux; kinh nghiệm CI/CD và monitoring.',
     260, 45),
    ('demo-site-reliability-engineer', 9002, 'devops', 'Site Reliability Engineer', 'fulltime', 'Ha Noi', 'UTC+7',
     2500, 4000, 'USD',
     'Theo dõi độ ổn định hệ thống, xử lý sự cố, tối ưu Kubernetes và Linux. Xây dựng dashboard và cảnh báo cho đội phát triển.',
     '4+ năm Linux, Kubernetes, Docker, CI/CD; biết monitoring; tư duy tự động hoá.',
     140, 40),
    ('demo-cloud-engineer-aws', 9002, 'cloud', 'Cloud Engineer AWS', 'contract', 'Remote', 'UTC+8',
     2000, 3000, 'USD',
     'Thiết kế hạ tầng cloud trên AWS bằng Terraform, tối ưu chi phí và bảo mật. Hợp tác với đội backend để triển khai service mới.',
     '3+ năm AWS, Terraform, Docker, Linux; kinh nghiệm mạng và bảo mật cloud.',
     120, 30),
    ('demo-mobile-flutter-developer', 9001, 'mobile', 'Mobile Flutter Developer', 'fulltime', 'Ho Chi Minh', 'UTC+7',
     1300, 2200, 'USD',
     'Phát triển ứng dụng di động bằng Flutter và Dart cho nền tảng tuyển dụng. Tích hợp API, thông báo đẩy và tối ưu trải nghiệm.',
     '2+ năm Flutter, Dart; đã phát hành app; biết REST API và Git.',
     205, 35),
    ('demo-android-kotlin-engineer', 9001, 'mobile', 'Android Kotlin Engineer', 'fulltime', 'Remote', 'UTC+7',
     1500, 2500, 'USD',
     'Xây dựng ứng dụng Android bằng Kotlin, làm việc với API backend và tối ưu hiệu năng. Làm việc remote theo múi giờ Việt Nam.',
     '3+ năm Kotlin, Android; kinh nghiệm phát hành Google Play; tiếng Anh đọc hiểu.',
     160, 42),
    ('demo-data-engineer', 9003, 'data-ai', 'Data Engineer', 'fulltime', 'Remote', 'UTC+7',
     2000, 3200, 'USD',
     'Xây dựng pipeline dữ liệu bằng Python, Kafka, Airflow và PostgreSQL. Đảm bảo chất lượng dữ liệu cho báo cáo và phân tích.',
     '3+ năm Python, PostgreSQL, Kafka; kinh nghiệm Airflow; biết Docker.',
     240, 50),
    ('demo-ai-llm-engineer', 9003, 'data-ai', 'AI/LLM Engineer', 'fulltime', 'Remote', 'UTC+7',
     2500, 4500, 'USD',
     'Phát triển chatbot và ứng dụng AI dùng LLM, Python và PyTorch. Thiết kế prompt, đánh giá chất lượng và tối ưu chi phí inference.',
     '3+ năm Python, AI/LLM, PyTorch; kinh nghiệm RAG; tiếng Anh tốt.',
     410, 60),
    ('demo-qa-automation-engineer', 9003, 'qa', 'QA Automation Engineer', 'fulltime', 'Ho Chi Minh', 'UTC+7',
     1100, 1800, 'USD',
     'Viết test tự động cho web bằng Playwright, Selenium và TypeScript. Duy trì pipeline CI/CD và báo cáo lỗi cho đội phát triển.',
     '2+ năm testing, Playwright hoặc Selenium; biết JavaScript/TypeScript; quen CI/CD.',
     130, 30),
    ('demo-security-engineer', 9002, 'security', 'Security Engineer', 'fulltime', 'Remote', 'UTC+7',
     2300, 3800, 'USD',
     'Đánh giá bảo mật ứng dụng web, rà soát Linux và cấu hình cloud. Xây dựng quy trình kiểm tra bảo mật trong pipeline CI/CD.',
     '3+ năm security, Linux; hiểu OWASP; kinh nghiệm pentest hoặc cloud security.',
     150, 45),
    ('demo-product-designer', 9001, 'product-design', 'Product Designer', 'fulltime', 'Ha Noi', 'UTC+7',
     1200, 2000, 'USD',
     'Thiết kế trải nghiệm cho website tuyển dụng remote bằng Figma và Design system. Làm việc cùng product và frontend để đưa thiết kế lên production.',
     '2+ năm UI/UX, Figma, design system; có portfolio; giao tiếp tiếng Anh cơ bản.',
     95, 35),
    ('demo-technical-product-manager', 9001, 'product-design', 'Technical Product Manager', 'fulltime', 'Remote', 'UTC+7',
     NULL, NULL, NULL,
     'Quản lý roadmap sản phẩm tuyển dụng remote, viết user story, phối hợp kỹ thuật và thiết kế. Làm việc Agile, họp bằng tiếng Anh.',
     '3+ năm product management; hiểu phát triển web; tiếng Anh tốt; kinh nghiệm Agile.',
     110, NULL),
    ('demo-go-backend-engineer', 9002, 'backend', 'Go Backend Engineer', 'fulltime', 'Remote', 'UTC+7',
     2000, 3300, 'USD',
     'Phát triển service backend hiệu năng cao bằng Go, Kubernetes và microservices. Thiết kế API, xử lý dữ liệu và tối ưu độ trễ.',
     '3+ năm Go, microservices, Kubernetes, Docker; kinh nghiệm PostgreSQL; tiếng Anh.',
     230, 50),
    ('demo-dotnet-developer', 9003, 'backend', '.NET Developer', 'fulltime', 'Da Nang', 'UTC+7',
     1400, 2300, 'USD',
     'Phát triển ứng dụng backend bằng C# và .NET, làm việc với PostgreSQL và REST API. Môi trường remote, có lộ trình lên senior.',
     '2+ năm C#, .NET, PostgreSQL; biết Git và Docker; tiếng Anh đọc hiểu.',
     115, 40),
    ('demo-junior-react-developer', 9001, 'frontend', 'Junior React Developer', 'parttime', 'Remote', 'UTC+7',
     600, 1000, 'USD',
     'Tham gia phát triển giao diện React và TypeScript, sửa lỗi UI và viết test cơ bản. Phù hợp sinh viên mới ra trường, làm part-time remote.',
     '1+ năm React, TypeScript cơ bản; biết Git; tiếng Anh cơ bản; ham học hỏi.',
     60, 30)
)
INSERT INTO jobs (
    hr_user_id, category_id, title, slug, job_type, location, timezone,
    salary_min, salary_max, currency, description, requirements,
    status, views, expires_at, created_at, updated_at
)
SELECT
    v.hr_user_id,
    c.id,
    v.title,
    v.slug,
    v.job_type,
    v.location,
    v.timezone,
    v.salary_min,
    v.salary_max,
    v.currency,
    v.description,
    v.requirements,
    'approved',
    v.views,
    CASE WHEN v.valid_days IS NULL THEN NULL
         ELSE now() + (v.valid_days || ' days')::interval END,
    now() - (v.views % 7) * interval '1 day',
    now() - (v.views % 7) * interval '1 day'
FROM demo_jobs v
JOIN categories c ON c.slug = v.category_slug;

WITH demo_job_tags (job_slug, tag_slug) AS (
    VALUES
    ('demo-senior-java-backend', 'java'),
    ('demo-senior-java-backend', 'spring-boot'),
    ('demo-senior-java-backend', 'postgresql'),
    ('demo-senior-java-backend', 'microservices'),
    ('demo-senior-java-backend', 'docker'),
    ('demo-senior-java-backend', 'english'),

    ('demo-java-spring-boot-developer', 'java'),
    ('demo-java-spring-boot-developer', 'spring-boot'),
    ('demo-java-spring-boot-developer', 'postgresql'),
    ('demo-java-spring-boot-developer', 'docker'),

    ('demo-react-frontend-engineer', 'react'),
    ('demo-react-frontend-engineer', 'typescript'),
    ('demo-react-frontend-engineer', 'nextjs'),
    ('demo-react-frontend-engineer', 'english'),

    ('demo-frontend-typescript-developer', 'react'),
    ('demo-frontend-typescript-developer', 'typescript'),
    ('demo-frontend-typescript-developer', 'english'),

    ('demo-fullstack-nodejs-engineer', 'nodejs'),
    ('demo-fullstack-nodejs-engineer', 'react'),
    ('demo-fullstack-nodejs-engineer', 'postgresql'),
    ('demo-fullstack-nodejs-engineer', 'redis'),

    ('demo-python-backend-developer', 'python'),
    ('demo-python-backend-developer', 'django'),
    ('demo-python-backend-developer', 'postgresql'),
    ('demo-python-backend-developer', 'docker'),

    ('demo-devops-engineer', 'docker'),
    ('demo-devops-engineer', 'kubernetes'),
    ('demo-devops-engineer', 'aws'),
    ('demo-devops-engineer', 'terraform'),
    ('demo-devops-engineer', 'linux'),
    ('demo-devops-engineer', 'ci-cd'),

    ('demo-site-reliability-engineer', 'linux'),
    ('demo-site-reliability-engineer', 'kubernetes'),
    ('demo-site-reliability-engineer', 'ci-cd'),
    ('demo-site-reliability-engineer', 'monitoring'),

    ('demo-cloud-engineer-aws', 'aws'),
    ('demo-cloud-engineer-aws', 'terraform'),
    ('demo-cloud-engineer-aws', 'docker'),
    ('demo-cloud-engineer-aws', 'linux'),

    ('demo-mobile-flutter-developer', 'flutter'),
    ('demo-mobile-flutter-developer', 'dart'),

    ('demo-android-kotlin-engineer', 'kotlin'),
    ('demo-android-kotlin-engineer', 'android'),

    ('demo-data-engineer', 'python'),
    ('demo-data-engineer', 'postgresql'),
    ('demo-data-engineer', 'kafka'),
    ('demo-data-engineer', 'airflow'),

    ('demo-ai-llm-engineer', 'python'),
    ('demo-ai-llm-engineer', 'ai'),
    ('demo-ai-llm-engineer', 'llm'),
    ('demo-ai-llm-engineer', 'pytorch'),

    ('demo-qa-automation-engineer', 'testing'),
    ('demo-qa-automation-engineer', 'playwright'),
    ('demo-qa-automation-engineer', 'selenium'),
    ('demo-qa-automation-engineer', 'ci-cd'),

    ('demo-security-engineer', 'security'),
    ('demo-security-engineer', 'linux'),

    ('demo-product-designer', 'design'),
    ('demo-product-designer', 'figma'),

    ('demo-technical-product-manager', 'agile'),
    ('demo-technical-product-manager', 'english'),

    ('demo-go-backend-engineer', 'go'),
    ('demo-go-backend-engineer', 'kubernetes'),
    ('demo-go-backend-engineer', 'microservices'),

    ('demo-dotnet-developer', 'csharp'),
    ('demo-dotnet-developer', 'dotnet'),
    ('demo-dotnet-developer', 'postgresql'),

    ('demo-junior-react-developer', 'react'),
    ('demo-junior-react-developer', 'typescript'),
    ('demo-junior-react-developer', 'english')
)
INSERT INTO job_tags (job_id, tag_id)
SELECT j.id, t.id
FROM demo_job_tags m
JOIN jobs j ON j.slug = m.job_slug
JOIN tags t ON t.slug = m.tag_slug
ON CONFLICT DO NOTHING;

COMMIT;

SELECT count(*) AS demo_jobs
FROM jobs
WHERE slug LIKE 'demo-%';
