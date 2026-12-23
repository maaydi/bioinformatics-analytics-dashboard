# Bioinformatics Analytics Dashboard

Explore UniProt protein data remotely or import it into PostgreSQL for local search and analytics. The dashboard supports saved filters, protein detail, comparison charts, and background exports to CSV, TSV, JSON, or Excel.

**[Developer documentation](documentation/README.md)** · **[Quick start](documentation/local-development.md)** · **[System architecture](documentation/architecture/system.md)**

## ✨ What It Does

| Explore and analyze | Save and share |
|---|---|
| Browse and filter the live UniProt catalog. | Save and reload filter combinations. |
| Import a UniProt `.dat` file or matching remote records into the local catalog. | Track import and export jobs. |
| Inspect protein details and visualize local aggregates. | Export selected fields through background pipelines. |

## 📸 Screenshots

### Login

![Login Screen](documentation/implementation/AUTH-001/login-screen.png)

### Dashboard

![Dashboard-01](documentation/implementation/DASH-001/dashboard-screen-01.png)
![Dashboard-02](documentation/implementation/DASH-001/dashboard-screen-02.png)

### Gene Explorer — Search & Browse

![Gene Explorer](documentation/implementation/GENE-003/explore-gene-screen.png)

### Advanced Filters

![Advanced Filters](documentation/implementation/GENE-002/apply-filters-screen.png)

### Protein Detail

![Protein Detail](documentation/implementation/DETAIL-001/gene-detail-summary.png)

### Analytics

![Analytics-01](documentation/implementation/ANALYTICS-001/analytics-1.png)
![Analytics-02](documentation/implementation/ANALYTICS-001/analytics-2.png)

### Compare

![Compare-01](documentation/implementation/COMPARE-001/compare-01.png)
![Compare-02](documentation/implementation/COMPARE-001/compare-02.png)

### Saved Filters

![Saved-Filters](documentation/implementation/FILTER-001/saved-filters.png)

### Export Data Via Pipeline

![Export-01](documentation/implementation/PIPE-001/export-steps.jpg)
![Export-02](documentation/implementation/PIPE-001/export-table.png)

### Import Admin — Progress Monitoring

![Import Admin](documentation/implementation/IMPORT-001/import-admin-screen.png)

### Account Settings

![Account Screen](documentation/implementation/AUTH-001/account-settings.png)

## 🏗️ Architecture

Angular calls six Spring Boot services through an API gateway. Gene exploration can use UniProt or local PostgreSQL; import and export use Spring Batch, and Kafka connects import completion to analytics refresh. See the [service ownership map](documentation/architecture/system.md#ownership) and [platform guide](documentation/architecture/platform.md) for runtime boundaries and deployment on Compose or Kubernetes.

## 🚀 Quick Start

Follow [local development](documentation/local-development.md) to configure, build, and start the full stack, then sign in with a [test account](documentation/local-development.md#test-accounts).

## 📁 Project Structure

The [developer index](documentation/README.md) maps tasks to services, source, and tests. The main entry points are [`frontend/`](frontend/), [`backend/`](backend/), [`backend-config/`](backend-config/), and [`devops/`](devops/).

## ⚡ Performance Targets

See the [original planning targets](documentation/overview.md#12-non-functional-requirements-nfrs). They are not current benchmark results.

## 🤝 Contributing

Start at the [developer index](documentation/README.md) and follow the [contribution rules](documentation/constitution.md). Use the [HTTP reference](documentation/api-contract.md) when changing a route or API contract.
