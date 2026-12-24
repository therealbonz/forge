# Pure-Ruby multi-stack project template generator for Forge.
# Produces clean, runnable initial scaffolds for Rails 8 API, Next.js 15 TS, Go HTTP API, and Android Compose.
module ProjectTemplates
  TEMPLATES = [
    {
      id: "rails",
      label: "Rails 8 API",
      stack: "Ruby 3.2 · Rails 8 · Docker",
      description: "Minimal JSON API with /health endpoint, Dockerfile, and routes."
    },
    {
      id: "nextjs",
      label: "Next.js TS",
      stack: "Next.js 15 · TypeScript · App Router",
      description: "App Router starter with typed page layout and /api/health route."
    },
    {
      id: "go",
      label: "Go API",
      stack: "Go 1.24 · net/http · Docker",
      description: "Zero-dependency HTTP server with /health handler, unit test, and Dockerfile."
    },
    {
      id: "android",
      label: "Android Compose",
      stack: "Kotlin · Jetpack Compose · Material 3",
      description: "Gradle Kotlin DSL Android app starter with MainActivity and Material 3 theme."
    }
  ].freeze

  module_function

  def list
    TEMPLATES
  end

  def valid_id?(id)
    TEMPLATES.any? { |t| t[:id] == id.to_s.downcase }
  end

  def find(id)
    TEMPLATES.find { |t| t[:id] == id.to_s.downcase }
  end

  def sanitize_repo_name(raw)
    cleaned = raw.to_s.downcase.gsub(/[^a-z0-9._-]+/, "-").gsub(/\A[-._]+|[-._]+\z/, "")
    cleaned[0, 60]
  end

  def sanitize_go_module(name)
    m = sanitize_repo_name(name).gsub(/[^a-z0-9_-]/, "-")
    m.empty? ? "forge-app" : m
  end

  def sanitize_kotlin_pkg(name)
    p = name.to_s.downcase.gsub(/[^a-z0-9]/, "")
    p = "forgeapp" if p.empty?
    p = "app#{p}" if p[0] =~ /\d/
    p[0, 24]
  end

  def detect_from_prompt(prompt)
    text = prompt.to_s.strip
    lower = text.downcase

    template =
      if lower.match?(/\b(next\.?js|nextjs|react|typescript|ts\s+web)\b/)
        "nextjs"
      elsif lower.match?(/\b(android|kotlin|compose|apk)\b/)
        "android"
      elsif lower.match?(/\b(go|golang)\b/)
        "go"
      elsif lower.match?(/\b(rails|ruby)\b/)
        "rails"
      end

    is_private =
      if lower.include?("public")
        false
      elsif lower.include?("private")
        true
      else
        true
      end

    name = nil
    if (m = text.match(/\b(?:called|named)\s+["'`]?([a-zA-Z0-9][a-zA-Z0-9._-]{1,50})["'`]?/i))
      name = sanitize_repo_name(m[1])
    elsif (m = text.match(/\b(?:repo|project)\s+["'`]?([a-zA-Z0-9][a-zA-Z0-9._-]{1,50})["'`]?/i))
      candidate = m[1].downcase
      name = sanitize_repo_name(m[1]) unless %w[called named for with from in on to a an the].include?(candidate)
    elsif (m = text.match(%r{\b[a-zA-Z0-9_.-]+/([a-zA-Z0-9][a-zA-Z0-9._-]{1,50})\b}))
      name = sanitize_repo_name(m[1])
    end

    {
      template: template,
      name: name,
      private: is_private,
      description: text[0, 140]
    }
  end

  def build(template:, name:, description: "")
    tid = template.to_s.downcase
    repo_name = sanitize_repo_name(name)
    raise ArgumentError, "Invalid repo name" if repo_name.empty?
    raise ArgumentError, "Unknown template: #{template}" unless valid_id?(tid)

    desc = description.to_s.strip
    desc = "Scaffolded by Forge Command Center (#{tid})." if desc.empty?

    case tid
    when "rails" then rails_files(repo_name, desc)
    when "nextjs" then nextjs_files(repo_name, desc)
    when "go" then go_files(repo_name, desc)
    when "android" then android_files(repo_name, desc)
    end
  end

  def rails_files(name, desc)
    {
      ".gitignore" => "log/*\ntmp/*\n.env\n*.env.local\nvendor/bundle/\n",
      "Gemfile" => <<~RUBY,
        source "https://rubygems.org"
        ruby ">= 3.2.0"

        gem "rails", "~> 8.0"
        gem "puma", "~> 6.4"
      RUBY
      "Dockerfile" => <<~DOCKER,
        FROM ruby:3.2-slim
        RUN apt-get update -qq && apt-get install -y --no-install-recommends build-essential && rm -rf /var/lib/apt/lists/*
        WORKDIR /app
        COPY Gemfile ./
        RUN bundle install
        COPY . .
        EXPOSE 3000
        CMD ["bundle", "exec", "puma", "-p", "3000"]
      DOCKER
      "config/routes.rb" => <<~RUBY,
        Rails.application.routes.draw do
          get "health", to: "health#show"
        end
      RUBY
      "app/controllers/health_controller.rb" => <<~RUBY,
        class HealthController < ActionController::API
          def show
            render json: { status: "ok", service: "#{name}" }
          end
        end
      RUBY
      "README.md" => <<~MD
        # #{name}

        #{desc}

        ## Stack
        - Ruby 3.2 + Rails 8 API + Puma + Docker
        - Health endpoint: `GET /health`

        ## Local Run
        ```bash
        bundle install
        bundle exec puma -p 3000
        ```
      MD
    }
  end

  def nextjs_files(name, desc)
    pkg = {
      name: name,
      version: "0.1.0",
      private: true,
      scripts: {
        dev: "next dev",
        build: "next build",
        start: "next start"
      },
      dependencies: {
        next: "^15.1.0",
        react: "^19.0.0",
        "react-dom": "^19.0.0"
      },
      devDependencies: {
        typescript: "^5.7.0",
        "@types/node": "^22.0.0",
        "@types/react": "^19.0.0"
      }
    }
    require "json"
    {
      ".gitignore" => "node_modules/\n.next/\nout/\n.env\n.env.local\n",
      "package.json" => JSON.pretty_generate(pkg) + "\n",
      "next.config.mjs" => "/** @type {import('next').NextConfig} */\nconst nextConfig = {};\nexport default nextConfig;\n",
      "tsconfig.json" => <<~JSON,
        {
          "compilerOptions": {
            "target": "ES2022",
            "lib": ["dom", "dom.iterable", "esnext"],
            "strict": true,
            "noEmit": true,
            "module": "esnext",
            "moduleResolution": "bundler",
            "jsx": "preserve",
            "plugins": [{ "name": "next" }]
          },
          "include": ["next-env.d.ts", "**/*.ts", "**/*.tsx"],
          "exclude": ["node_modules"]
        }
      JSON
      "app/layout.tsx" => <<~TSX,
        import React from "react";

        export const metadata = {
          title: "#{name}",
          description: "#{desc.gsub('"', "'")}"
        };

        export default function RootLayout({ children }: { children: React.ReactNode }) {
          return (
            <html lang="en">
              <body style={{ fontFamily: "system-ui, sans-serif", margin: 0, background: "#0b111b", color: "#e5edf5" }}>
                {children}
              </body>
            </html>
          );
        }
      TSX
      "app/page.tsx" => <<~TSX,
        export default function HomePage() {
          return (
            <main style={{ maxWidth: 720, margin: "4rem auto", padding: "0 1.5rem" }}>
              <h1>#{name}</h1>
              <p>#{desc}</p>
            </main>
          );
        }
      TSX
      "app/api/health/route.ts" => <<~TS,
        export async function GET() {
          return Response.json({ status: "ok", service: "#{name}" });
        }
      TS
      "README.md" => <<~MD
        # #{name}

        #{desc}

        ## Quick Start
        ```bash
        npm install
        npm run dev
        ```
        Health endpoint: `GET /api/health`
      MD
    }
  end

  def go_files(name, desc)
    mod = sanitize_go_module(name)
    {
      ".gitignore" => "bin/\n*.exe\n.env\n",
      "go.mod" => "module #{mod}\n\ngo 1.24\n",
      "main.go" => <<~GO,
        package main

        import (
        	"encoding/json"
        	"log"
        	"net/http"
        	"os"
        )

        func healthHandler(w http.ResponseWriter, r *http.Request) {
        	w.Header().Set("Content-Type", "application/json")
        	_ = json.NewEncoder(w).Encode(map[string]string{
        		"status":  "ok",
        		"service": "#{name}",
        	})
        }

        func main() {
        	port := os.Getenv("PORT")
        	if port == "" {
        		port = "8080"
        	}
        	mux := http.NewServeMux()
        	mux.HandleFunc("/health", healthHandler)
        	log.Printf("#{name} listening on :%s", port)
        	log.Fatal(http.ListenAndServe(":"+port, mux))
        }
      GO
      "main_test.go" => <<~GO,
        package main

        import (
        	"net/http"
        	"net/http/httptest"
        	"testing"
        )

        func TestHealthHandler(t *testing.T) {
        	req := httptest.NewRequest(http.MethodGet, "/health", nil)
        	rec := httptest.NewRecorder()
        	healthHandler(rec, req)
        	if rec.Code != http.StatusOK {
        		t.Fatalf("expected 200, got %d", rec.Code)
        	}
        }
      GO
      "Dockerfile" => <<~DOCKER,
        FROM golang:1.24-alpine AS build
        WORKDIR /src
        COPY go.mod ./
        COPY . .
        RUN CGO_ENABLED=0 go build -o /app/server .

        FROM alpine:3.20
        COPY --from=build /app/server /server
        EXPOSE 8080
        CMD ["/server"]
      DOCKER
      "README.md" => <<~MD
        # #{name}

        #{desc}

        ## Quick Start
        ```bash
        go test ./...
        go run .
        ```
        Health endpoint: `GET /health`
      MD
    }
  end

  def android_files(name, desc)
    pkg = sanitize_kotlin_pkg(name)
    {
      ".gitignore" => ".gradle/\nbuild/\nlocal.properties\n*.jks\n*.keystore\n*.apk\n",
      "settings.gradle.kts" => <<~KTS,
        pluginManagement {
            repositories {
                google()
                mavenCentral()
                gradlePluginPortal()
            }
        }
        dependencyResolutionManagement {
            repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
            repositories {
                google()
                mavenCentral()
            }
        }
        rootProject.name = "#{name}"
        include(":app")
      KTS
      "build.gradle.kts" => <<~KTS,
        plugins {
            id("com.android.application") version "8.6.1" apply false
            id("org.jetbrains.kotlin.android") version "2.0.21" apply false
            id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
        }
      KTS
      "app/build.gradle.kts" => <<~KTS,
        plugins {
            id("com.android.application")
            id("org.jetbrains.kotlin.android")
            id("org.jetbrains.kotlin.plugin.compose")
        }

        android {
            namespace = "com.example.#{pkg}"
            compileSdk = 35
            defaultConfig {
                applicationId = "com.example.#{pkg}"
                minSdk = 26
                targetSdk = 35
                versionCode = 1
                versionName = "0.1.0"
            }
            buildFeatures { compose = true }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            kotlinOptions { jvmTarget = "17" }
        }

        dependencies {
            implementation(platform("androidx.compose:compose-bom:2024.10.01"))
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.compose.material3:material3")
        }
      KTS
      "app/src/main/AndroidManifest.xml" => <<~XML,
        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
            <application android:label="#{name}">
                <activity android:name=".MainActivity" android:exported="true">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN" />
                        <category android:name="android.intent.category.LAUNCHER" />
                    </intent-filter>
                </activity>
            </application>
        </manifest>
      XML
      "app/src/main/java/com/example/#{pkg}/MainActivity.kt" => <<~KT,
        package com.example.#{pkg}

        import android.os.Bundle
        import androidx.activity.ComponentActivity
        import androidx.activity.compose.setContent
        import androidx.compose.foundation.layout.Box
        import androidx.compose.foundation.layout.fillMaxSize
        import androidx.compose.material3.MaterialTheme
        import androidx.compose.material3.Surface
        import androidx.compose.material3.Text
        import androidx.compose.ui.Alignment
        import androidx.compose.ui.Modifier

        class MainActivity : ComponentActivity() {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                setContent {
                    MaterialTheme {
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("Hello from #{name}")
                            }
                        }
                    }
                }
            }
        }
      KT
      "README.md" => <<~MD
        # #{name}

        #{desc}

        ## Stack
        - Kotlin + Jetpack Compose + Material 3 (`com.example.#{pkg}`)
      MD
    }
  end
end
