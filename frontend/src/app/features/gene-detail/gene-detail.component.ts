import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  OnInit,
  PLATFORM_ID,
  signal
} from '@angular/core';
import {isPlatformBrowser} from '@angular/common';
import {MatTabsModule} from '@angular/material/tabs';
import {GenesService} from '@features/genes/genes.service';
import {BreadcrumbItem, BreadcrumbsComponent} from '@shared/components/breadcrumbs/breadcrumbs.component';
import {ProteinDetail, PublicationItem} from '@core/models/protein.model';
import {EVIDENCE_LEVEL_MESSAGES} from '@shared/messages/protein.messages';
import {GENE_DETAIL_MESSAGES} from './gene-detail.messages';
import {LoadingSpinnerComponent} from '@shared/components/loading-spinner/loading-spinner.component';
import {MatCard} from '@angular/material/card';
import {MatError} from '@angular/material/input';
import {MatIcon} from '@angular/material/icon';
import {MatTooltip} from '@angular/material/tooltip';
import {MatButtonModule} from '@angular/material/button';
import {takeUntilDestroyed} from '@angular/core/rxjs-interop';
import {HttpErrorResponse} from '@angular/common/http';
import {RouterLink} from '@angular/router';
import {formatDate} from '@shared/utils/date-formatter';

/**
 * Gene Detail page — Epic 5 (US-15, US-16, US-17).
 *
 * Displays a single protein entry with tabs:
 *   Summary | Sequence | Features | Cross-References | Taxonomy | Publications | Similar Proteins
 *
 * Route: /genes/:id  (id bound via input() with withComponentInputBinding)
 * Data source: GET /api/genes/{id} → ProteinDetail
 * Performance target: documentation/overview.md
 *
 */
@Component({
  selector: 'app-gene-detail',
  imports: [
    MatTabsModule,
    BreadcrumbsComponent,
    LoadingSpinnerComponent,
    MatCard,
    MatError,
    MatIcon,
    MatTooltip,
    MatButtonModule,
    RouterLink
  ],
  templateUrl: './gene-detail.component.html',
  styleUrl: './gene-detail.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneDetailComponent implements OnInit {
  protected readonly messages = GENE_DETAIL_MESSAGES;
  loading = signal<boolean>(true);
  readonly accession = input.required<string>();
  proteinDetails = signal<ProteinDetail | null>(null);
  notFound = signal<boolean>(false);
  errorMessage = signal<string | null>(null);
  readonly copyFeedbackMessage = signal<string | null>(null);
  readonly breadcrumbItems = computed<readonly BreadcrumbItem[]>(() => {
    return [
      {label: this.messages.dashboard, routerLink: ['/']},
      {label: this.messages.explorer, routerLink: ['/genes']},
      {label: this.messages.detail, isActive: true},
    ];
  });
  private readonly service = inject(GenesService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);
  private clearCopyMessageTimerId: ReturnType<typeof setTimeout> | null = null;

  ngOnInit(): void {
    this.service.getByAccession(this.accession())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.proteinDetails.set(result);
          this.notFound.set(false);
          this.errorMessage.set(null);
          this.loading.set(false);
        },
        error: (err: HttpErrorResponse) => {
          this.proteinDetails.set(null);

          if (err.status === 404) {
            this.notFound.set(true);
            this.errorMessage.set(null);
            this.loading.set(false);
            return;
          }

          this.notFound.set(false);
          this.errorMessage.set(this.messages.loadFailed);
          this.loading.set(false);
        }
      });
  }

  evidenceLevelStr(): string {
    const level = this.proteinDetails()?.evidenceLevel;
    if (level) {
      return this.messages.evidenceLevel(EVIDENCE_LEVEL_MESSAGES[level], level);
    }
    return this.messages.unknownEvidence;
  }

  reviewBadgeClass(): string {
    return `review-badge ${this.proteinDetails()?.reviewed ? 'is-reviewed' : 'not-reviewed'}`;
  }

  evidenceBadgeClass(): string {
    return `evidence-badge level-${this.proteinDetails()?.evidenceLevel ?? 'undefined'}`;
  }

  async copyAccessionToClipboard(): Promise<void> {
    const accession = this.proteinDetails()?.accession;
    if (!accession || !isPlatformBrowser(this.platformId)) {
      return;
    }
    try {
      await navigator.clipboard.writeText(accession);
      this.showCopyFeedback(this.messages.copied);
    } catch {
      this.showCopyFeedback(this.messages.copyFailed);
    }
  }

  copyTooltipLabel(): string {
    return this.copyFeedbackMessage() ?? this.messages.copyAccession;
  }

  private showCopyFeedback(message: string): void {
    if (this.clearCopyMessageTimerId) {
      clearTimeout(this.clearCopyMessageTimerId);
    }

    this.copyFeedbackMessage.set(message);
    this.clearCopyMessageTimerId = setTimeout(() => {
      this.copyFeedbackMessage.set(null);
    }, 1800);
  }

  /** Returns a CSS modifier class for a given featureType chip. */
  featureTypeClass(featureType: string): string {
    return `feature-type-chip feature-type-chip--${featureType.toLowerCase()}`;
  }

  /** Strip surrounding quotes from a raw API note/featureId/evidence string. */
  stripQuotes(value: string | null | undefined): string {
    if (!value) return this.messages.missingValue;
    return value.replace(/^"|"$/g, '');
  }

  /** Build external URL for known cross-reference providers. */
  crossReferenceUrl(source: string | null | undefined, identifier: string | null | undefined): string | null {
    if (!source || !identifier || identifier === '-') {
      return null;
    }

    const encodedIdentifier = encodeURIComponent(identifier);
    switch (source) {
      case 'RefSeq':
        return `https://www.ncbi.nlm.nih.gov/protein/${encodedIdentifier}`;
      case 'KEGG':
        return `https://www.genome.jp/entry/${encodedIdentifier}`;
      case 'EMBL':
        return `https://www.ebi.ac.uk/ena/browser/view/${encodedIdentifier}`;
      case 'Proteomes':
        return `https://www.uniprot.org/proteomes/${encodedIdentifier}`;
      case 'OrthoDB':
        return `https://www.orthodb.org/?query=${encodedIdentifier}`;
      default:
        return null;
    }
  }

  /** Build external PubMed URL when publication has a valid PubMed ID. */
  publicationPubMedUrl(publication: PublicationItem): string | null {
    if (!publication.pubmedId) {
      return null;
    }

    return `https://pubmed.ncbi.nlm.nih.gov/${encodeURIComponent(publication.pubmedId)}`;
  }

  /** Build canonical DOI URL when publication has a DOI value. */
  publicationDoiUrl(publication: PublicationItem): string | null {
    if (!publication.doi) {
      return null;
    }

    return `https://doi.org/${encodeURIComponent(publication.doi)}`;
  }

  /** Safely parse molecular weight as number with K suffix if > 1000. */
  formatMolecularWeight(): string {
    const weight = this.proteinDetails()?.molecularWeight;
    if (!weight) return this.messages.missingValue;
    return this.messages.weight(weight);
  }

  /** Get display text for null/empty arrays. */
  getDisplayValue(value: string | string[] | null | undefined): string {
    if (!value) return this.messages.missingValue;
    if (Array.isArray(value)) return value.length > 0 ? value.join(', ') : this.messages.missingValue;
    return value;
  }

  protected readonly formatDate = formatDate;
}
