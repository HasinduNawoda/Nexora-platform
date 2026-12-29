import StaticPageLayout, { Section } from "../../components/StaticPageLayout";
import { SITE } from "../../lib/siteConfig";

const LAST_UPDATED = "December 2026";

export default function PrivacyPolicy() {
  return (
    <StaticPageLayout title="Privacy Policy" subtitle={`Last updated: ${LAST_UPDATED}`}>
      <div className="rounded-md border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
        This is a plain-language draft written to accurately describe how {SITE.name} currently
        operates. It hasn&apos;t been reviewed by a lawyer. If you start running paid ads or serving
        readers under GDPR/UK GDPR specifically, have this reviewed by a qualified professional
        before relying on it.
      </div>

      <Section heading="Who we are">
        <p>
          {SITE.name} is an independent technology news site. This policy explains what
          information we collect from visitors and how it&apos;s used. If you have questions, contact
          us at{" "}
          <a href={`mailto:${SITE.contactEmail}`} className="text-[#3D5AFE] hover:underline">
            {SITE.contactEmail}
          </a>
          .
        </p>
      </Section>

      <Section heading="Information we collect">
        <p>
          You can read {SITE.name} without creating an account. If you choose to register a reader
          account, we store your username, password hash, optional email address and profile avatar,
          as well as comments, bookmarks, likes, and reading preferences you create. Our hosting
          and edge providers also process standard technical request metadata (such as IP address,
          browser type, and requested paths) for security rate limiting and bot protection.
        </p>
      </Section>

      <Section heading="Cookies">
        <p>
          We use strictly necessary first-party cookies (<code>nexora_session</code> and{" "}
          <code>nexora_csrf</code>) to keep signed-in sessions active and protect requests against
          cross-site request forgery, along with a lightweight preference cookie (
          <code>nexora_consent</code>) to remember your cookie banner choice. We do not use
          third-party advertising or cross-site tracking cookies. You can update your choice
          anytime using <strong>Cookie Settings</strong> in the footer.
        </p>
      </Section>

      <Section heading="Third-party links">
        <p>
          Articles and the footer may link to third-party sites and social platforms (including
          Facebook, Instagram, TikTok, and YouTube once those accounts are live). Those platforms
          have their own privacy policies, and we're not responsible for how they handle your
          data.
        </p>
      </Section>

      <Section heading="Children's privacy">
        <p>
          {SITE.name} is not directed at children under 13, and we don't knowingly collect
          personal information from children.
        </p>
      </Section>

      <Section heading="Changes to this policy">
        <p>
          As {SITE.name} adds features — accounts, a newsletter, comments — this policy will be
          updated to reflect what data those features actually collect. Check back here if you
          want the current version.
        </p>
      </Section>

      <Section heading="Contact">
        <p>
          Questions about this policy can go to{" "}
          <a href={`mailto:${SITE.contactEmail}`} className="text-[#3D5AFE] hover:underline">
            {SITE.contactEmail}
          </a>
          .
        </p>
      </Section>
    </StaticPageLayout>
  );
}
