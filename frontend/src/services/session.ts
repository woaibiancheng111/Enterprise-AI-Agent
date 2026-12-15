import { ref } from "vue";
import { getCurrentUser, getAuthToken } from "./enterpriseApi";
import type { UserProfile } from "../types/enterprise";

export const currentUser = ref<UserProfile | null>(null);

export function setCurrentUser(user: UserProfile | null): void {
  currentUser.value = user;
}

export async function ensureCurrentUser(): Promise<UserProfile | null> {
  if (currentUser.value) {
    return currentUser.value;
  }
  if (!getAuthToken()) {
    return null;
  }
  currentUser.value = await getCurrentUser();
  return currentUser.value;
}
