type Draft = Record<string, unknown>;

class DraftState {
  private activeUser?: number;
  private suspendedUser?: number;
  private drafts = new Map<string, Draft>();

  activate(userId: number): void {
    const sameUser = this.activeUser === userId || this.suspendedUser === userId;
    if (!sameUser) this.drafts.clear();
    this.activeUser = userId;
    this.suspendedUser = undefined;
  }

  suspend(userId?: number): void {
    if (userId === undefined) {
      this.suspendedUser ??= this.activeUser;
      this.activeUser = undefined;
      return;
    }
    const sameUser = this.activeUser === userId || this.suspendedUser === userId;
    if (!sameUser) this.drafts.clear();
    this.activeUser = undefined;
    this.suspendedUser = userId;
  }

  set(userId: number, form: string, objectId: string, value: Draft): void {
    if (this.activeUser === userId) this.drafts.set(`${userId}:${form}:${objectId}`, { ...value });
  }

  get(userId: number, form: string, objectId: string): Draft | undefined {
    if (this.activeUser !== userId) return undefined;
    const draft = this.drafts.get(`${userId}:${form}:${objectId}`);
    return draft && { ...draft };
  }

  delete(userId: number, form: string, objectId: string): void {
    if (this.activeUser === userId) this.drafts.delete(`${userId}:${form}:${objectId}`);
  }

  clear(): void {
    this.drafts.clear();
    this.activeUser = undefined;
    this.suspendedUser = undefined;
  }
}

export const draftState = new DraftState();
