import AppHeader from "@/components/AppHeader";
import AuthForm from "@/components/AuthForm";

export const metadata = {
  title: "Sign in — Krikbuzz Live"
};

export default function LoginPage() {
  return (
    <>
      <AppHeader showBackToMatches />
      <AuthForm mode="login" />
    </>
  );
}
