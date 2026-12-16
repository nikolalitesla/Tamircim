/** `admin_list_business_applications` RPC'sinin döndürdüğü başvuru satırı. */
export interface BusinessApplication {
  id: string;
  applicant_id: string;
  business_name: string;
  description: string | null;
  phone: string | null;
  email: string | null;
  address: string;
  city: string;
  district: string | null;
  status: string;
  admin_note: string | null;
  reviewed_by: string | null;
  reviewed_at: string | null;
  created_at: string;
  updated_at: string;
}

/** `admin_list_business_application_documents` RPC'sinin döndürdüğü belge satırı. */
export interface ApplicationDocument {
  id: string;
  application_id: string;
  file_name: string;
  mime_type: string;
  file_size: number;
  storage_path: string;
  uploaded_by: string;
  created_at: string;
}

/** `admin_list_reviews` RPC'sinin döndürdüğü değerlendirme satırı. */
export interface ReviewRow {
  id: string;
  author_id: string;
  author_display_name: string;
  target_type: "business" | "mechanic";
  target_id: string;
  target_name: string | null;
  rating: number;
  comment: string;
  is_hidden: boolean;
  hidden_reason: string | null;
  moderated_by: string | null;
  moderated_at: string | null;
  created_at: string;
  updated_at: string;
}
