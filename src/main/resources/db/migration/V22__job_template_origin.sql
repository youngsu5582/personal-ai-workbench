-- 템플릿으로 접수한 작업이 어느 템플릿에서 왔는지와, 템플릿의 작업 이름 틀을 실행 변수로 채운 이름.
-- template_uuid 에 FK 를 걸지 않는다. 작업은 기록이라, 템플릿을 지워도 어느 템플릿에서 왔는지가 남아야 한다.
ALTER TABLE generation_jobs ADD COLUMN template_uuid uuid;
ALTER TABLE generation_jobs ADD COLUMN name varchar(255);
