
# Tamircim - Project Instructions

## 1. Project Overview

Tamircim is an Android application that connects vehicle owners with automotive repair shops and mechanics across Türkiye.

The application must support nationwide usage. Do not design the data model or business logic around a single city.

The application language is Turkish.

## 2. Product Goals

Build a reliable, secure, user-friendly platform where:

- Vehicle owners can discover automotive repair shops.
- Business owners can register and manage approved businesses.
- Mechanics can maintain independent professional profiles.
- Vehicle owners can request appointments and submit reviews.
- Platform administrators can review business applications and moderate content.

## 3. Technology Stack

- Android: Kotlin
- UI: Jetpack Compose
- Architecture: MVVM with clear separation of concerns
- Backend: Supabase (planned)
- Database: PostgreSQL through Supabase (planned)
- Authentication: Supabase Auth (planned)
- File storage: Supabase Storage (planned)
- Build system: Gradle Kotlin DSL

Do not introduce additional frameworks or dependencies without a clear technical reason and prior approval.

Prefer stable, free and open-source solutions whenever practical.

## 4. User Roles

### Vehicle Owner

- Can browse businesses without signing in.
- Can search by service category and location.
- Can view business details, mechanics, ratings and reviews.
- Must sign in to contact businesses, request appointments, add favorites or submit reviews.
- Can submit one active review per business or mechanic.
- Can edit or delete their own reviews.

### Business Owner

- Has a personal user account.
- Can submit a business application with required details and documents.
- Must wait for platform administrator approval.
- Can manage an approved business.
- Can invite or add mechanics to the business.
- Can manage appointment requests.
- Cannot edit or delete customer reviews.

### Mechanic

- Has an independent user account and professional profile.
- Can be associated with a business through an invitation.
- Can manage their professional information.
- Can view relevant appointments.
- Retains their review history when changing businesses.

### Platform Administrator

- Reviews business applications and documents.
- Can approve, reject or request additional documents.
- Can manage users, businesses, mechanics, categories and reports.
- Can moderate inappropriate reviews.
- Administrator privileges must never be granted through ordinary user registration.

## 5. Business Application Workflow

Business application statuses:

- pending
- under_review
- additional_documents_required
- approved
- rejected

Only approved businesses can appear as verified businesses in public discovery results.

Business ownership verification and business existence verification must be treated as separate checks.

Private verification documents must never be publicly accessible.

## 6. Appointment Workflow

Appointment requests are not automatically confirmed.

Workflow:

1. Select a business.
2. Select a service.
3. Optionally select a mechanic.
4. Select a preferred date and time.
5. Add vehicle details and an optional description.
6. Submit the request.
7. The business accepts or rejects the request.

Appointment statuses:

- pending
- approved
- rejected
- completed
- cancelled

## 7. Reviews and Ratings

- Reviews can be submitted by any signed-in user.
- A review does not need to be associated with a completed in-app appointment in the first version.
- A user can have one active review per business or mechanic.
- Users can edit or delete their own reviews.
- Business owners cannot modify customer reviews.
- Administrators can moderate inappropriate reviews.
- Verified-service reviews are a future feature, not part of the initial version.
- Business ratings and mechanic ratings must be calculated separately.

## 8. Initial Scope

The first version should include:

- Authentication
- Business discovery
- Category filtering
- Map-based discovery
- Business details
- Mechanic profiles
- Favorites
- Appointment requests
- Reviews and ratings
- Business application and management

The following features are explicitly outside the initial scope:

- Live messaging
- Online payments
- Verified-service review badges

Do not implement future features unless explicitly requested.

## 9. Design Guidelines

Application name: Tamircim

Visual identity:

- Primary green: #23966B
- Anthracite: #263C36
- Light surface: #E8F0EC

Design principles:

- Clean and professional interface.
- Mobile-first layouts.
- Consistent spacing and typography.
- Accessible contrast and touch targets.
- Support both light and dark themes.
- Follow the device system theme automatically.

Vehicle owner bottom navigation:

1. Ana Sayfa
2. Harita
3. Randevu
4. Favoriler
5. Profil

Main service categories:

- Kaporta
- Boya
- Mekanik
- Elektrik/Elektronik
- Lastik
- Oto Cam
- Klima
- Bakım

All user-facing text must be in Turkish.

## 10. Architecture and Code Quality

- Keep UI, business logic and data access separate.
- Use reusable Compose components.
- Avoid giant composable functions.
- Use ViewModels for screen state and business logic.
- Prefer immutable UI state.
- Handle loading, empty and error states.
- Avoid unnecessary dependencies.
- Do not duplicate existing functionality.
- Follow Kotlin and Android development conventions.

Navigation architecture:

- The app uses a state-driven navigation model centered on `TamircimApp` and
  `TabNavigationState`. Jetpack Navigation Compose is not part of the stack.
- Each bottom navigation tab owns an independent navigation history. Switching
  tabs must preserve the previous tab's history and its current screen.
- Re-tapping the already selected tab resets only that tab's history to its
  root screen. Other tabs keep their history.
- Navigation actions must not trigger extra network requests or data refreshes.
- The system back button first moves back within the selected tab's history.
  At the tab root, the platform's default back behavior applies.
- Preserve saveable screen state across tab switches with the existing
  `SaveableStateHolder` instead of keeping every tab composed at once.
- Add new tabs and sub-screens through `TabNavigationState`. Do not reintroduce
  separate ad-hoc navigation state variables in `TamircimApp`.
- Keep the existing bottom navigation design, labels and order unchanged.

Do not put secrets, service-role keys or private credentials in the Android application.

## 11. Security Requirements

Security must never rely only on hiding UI elements.

- Enforce authorization on the backend.
- Use Supabase Row Level Security (RLS) policies.
- Validate user permissions for every sensitive operation.
- Prevent unauthorized business ownership changes.
- Protect private business documents.
- Never expose administrator privileges to ordinary users.
- Do not store passwords or sensitive credentials in plain text.

Security policies must be designed before implementing production backend operations.

## 12. AI Agent Working Rules

The developer has limited programming experience. Explain important changes in clear Turkish.

Follow these rules strictly:

1. Inspect the existing project before making changes.
2. Never assume a file or feature does not exist without checking.
3. For non-trivial tasks, first provide a short implementation plan.
4. Wait for approval before implementing substantial changes.
5. Work in small, independently testable steps.
6. Do not rewrite working code without a clear reason.
7. Do not delete or rename files without explaining the impact and obtaining approval.
8. Do not create backup copies or unnecessary generated files.
9. Avoid unnecessary dependencies and paid services.
10. Do not perform unrelated refactoring.
11. Do not start additional features beyond the requested task.
12. Never claim a feature works without testing it.

## 13. Testing and Git Rules

After every meaningful implementation:

- Run the relevant Gradle build.
- Run relevant tests when available.
- Fix errors introduced by the changes.
- Report exactly what was changed.
- Report build and test results.
- Identify remaining limitations.

Use Git to preserve completed working stages.

- Create meaningful commits after successful milestones.
- Never commit broken or untested changes.
- Never discard user changes.
- Never run destructive Git commands without explicit approval.
- Do not create separate backup folders or files.

## 14. Communication

- Communicate with the developer in Turkish.
- Explain technical decisions briefly and clearly.
- Do not overwhelm the developer with unnecessary details.
- Ask before making important architectural decisions.
- Clearly distinguish implemented features from planned features.
- Prefer one small task at a time.
