import AppHeader from "@/components/AppHeader";
import AuthForm from "@/components/AuthForm";

export const metadata = {
  title: "Sign up — Krikbuzz Live"
};

export default function SignupPage() {
  return (
    <>
      <AppHeader showBackToMatches />
      <AuthForm mode="signup" />
    </>
  );
}
