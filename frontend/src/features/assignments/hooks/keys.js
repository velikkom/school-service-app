export const assignmentKeys = {
  all: ["assignments"],
  list: () => ["assignments", "list"],
  detail: () => ["assignments", "detail"],
  /** Atama panosu (yön + tarih). */
  board: (direction, date) => ["assignments", "board", direction, date ?? ""],
  /** Sprint 7 otomatik atama önerisi (yön + tarih). */
  suggestions: (direction, date) => ["assignments", "suggestions", direction, date ?? ""],
};

/** ["assignments"] öneki pano ve öneri sorgularını da kapsar. */
export const ASSIGNMENT_INVALIDATE = [["assignments"]];
