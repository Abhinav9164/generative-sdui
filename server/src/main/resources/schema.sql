create table if not exists screen (
  id varchar(36) primary key,
  name varchar(200) not null,
  created_at timestamp default current_timestamp
);
create table if not exists screen_version (
  screen_id varchar(36) not null references screen(id),
  number int not null,
  document clob not null,
  prompt varchar(4000) not null,
  source_type varchar(20) not null,
  created_at timestamp default current_timestamp,
  primary key (screen_id, number)
);
alter table screen add column if not exists slug varchar(60);
alter table screen add column if not exists published_version int;
create unique index if not exists screen_slug on screen(slug);
create table if not exists slot (
  name varchar(60) primary key,
  screen_id varchar(36) not null references screen(id)
);
create table if not exists project (
  id varchar(36) primary key,
  name varchar(200) not null,
  stage varchar(20) not null,
  state clob not null,
  updated_at timestamp not null
);
