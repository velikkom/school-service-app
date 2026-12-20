import Image from "next/image";
import Link from "next/link";
import styles from "../style/landing.module.scss";
import { LANDING_CONTACT } from "../landingContent";
import LandingNav from "./LandingNav";
import HeroPhonePreview from "./HeroPhonePreview";
import LiveLocationPreview from "./LiveLocationPreview";

/**
 * Herkese açık veli landing sayfası (oturumsuz `/`). Kaynak: docs/design/parent-landing-prototype
 * (2026-11-30). Metinler uygulamanın gerçek ekran adları ve akışlarıyla eşleşir (PARENT menüsü, Bugünkü Servis,
 * Yoklama Geçmişi, Ödemeler ve Ekstre, kayıt talebi, Sprint 4–5 veli haritası ve şoför konum paylaşımı). Önizlemelerdeki kayıtlar örnektir ve öyle etiketlenmiştir.
 * Yeni özellik vaadi eklemeden önce docs/API.md ve docs/RBAC_MATRIX.md doğrulanmalıdır.
 */

const ArrowIcon = () => (
  <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20">
    <path
      fill="none"
      stroke="currentColor"
      strokeWidth="2.2"
      strokeLinecap="round"
      strokeLinejoin="round"
      d="M5 12h14m-6-6 6 6-6 6"
    />
  </svg>
);

const BusIcon = () => (
  <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
    <path
      fill="currentColor"
      d="M5 4.5A2.5 2.5 0 0 1 7.5 2h9A2.5 2.5 0 0 1 19 4.5V16a2 2 0 0 1-1 1.73V20a1 1 0 0 1-1 1h-1a1 1 0 0 1-1-1v-2H9v2a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-2.27A2 2 0 0 1 5 16V4.5ZM7 6v5h10V6H7Zm1 7.5a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Zm8 0a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Z"
    />
  </svg>
);

const CONTACT_FIELDS = [
  ["company", "Firma"],
  ["phone", "Telefon"],
  ["email", "E-posta"],
  ["address", "Adres"],
];

function ContactList() {
  const rows = CONTACT_FIELDS.filter(([key]) => LANDING_CONTACT[key]);
  if (rows.length === 0) return null;
  return (
    <dl className="contact">
      {rows.map(([key, label]) => (
        <div key={key}>
          <dt>{label}</dt>
          <dd>
            {key === "phone" ? (
              <a href={`tel:${LANDING_CONTACT.phone.replace(/\s+/g, "")}`}>{LANDING_CONTACT.phone}</a>
            ) : key === "email" ? (
              <a href={`mailto:${LANDING_CONTACT.email}`}>{LANDING_CONTACT.email}</a>
            ) : (
              LANDING_CONTACT[key]
            )}
          </dd>
        </div>
      ))}
    </dl>
  );
}

export default function LandingPage() {
  return (
    <div className={styles.root}>
      <a className="skip" href="#ana-icerik">
        İçeriğe geç
      </a>

      <header className="topbar">
        <div className="wrap topbar__inner">
          <a className="brand" href="#ust" aria-label="ServisFlow ana sayfa">
            <span className="brand__mark" aria-hidden="true">
              <BusIcon />
            </span>
            <span className="brand__name">ServisFlow</span>
          </a>
          <LandingNav />
        </div>
      </header>

      <main id="ana-icerik">
        <section className="hero" id="ust" aria-labelledby="hero-baslik">
          <div className="wrap hero__grid">
            <div className="hero__copy">
              <p className="eyebrow">Veliler için ServisFlow</p>
              <h1 id="hero-baslik">Çocuğunuzun servis yolculuğundan haberdar olun.</h1>
              <p className="hero__lede">Servise biniş ve iniş kayıtlarını veli panelinizden görün.</p>
              <div className="hero__actions">
                <Link className="btn btn--amber btn--lg" href="/login">
                  Giriş
                  <ArrowIcon />
                </Link>
                <Link className="btn btn--ghost btn--lg" href="/kayit-talebi">
                  Kayıt ol
                </Link>
              </div>
              <p className="hero__note">
                Hesabınızı servis firmanız açar ya da siz kayıt talebi bırakırsınız; talep, e-posta doğrulaması ve
                yönetici onayıyla hesaba dönüşür. Giriş için e-posta adresinizi ve şifrenizi kullanın.
              </p>
            </div>

            <div className="hero__visual">
              <figure className="scene">
                <Image
                  src="/images/landing/hero-morning.svg"
                  width={800}
                  height={600}
                  priority
                  unoptimized
                  alt="Sabah ışığında bir ebeveyn, sırt çantalı çocuğunu kapısı açık sarı okul servisine uğurluyor."
                />
              </figure>
              <HeroPhonePreview />
            </div>
          </div>
        </section>

        <section className="how" id="nasil-calisir" aria-labelledby="how-baslik" tabIndex={-1}>
          <div className="wrap">
            <p className="eyebrow eyebrow--dark">Üç adımda</p>
            <h2 id="how-baslik">Nasıl çalışır?</h2>
            <p className="section-lede">
              Servis görevlisinin girdiği kayıtlar, veli panelinizde çocuğunuzun adıyla görünür.
            </p>
            <ol className="steps">
              <li className="step">
                <span className="step__num" aria-hidden="true">
                  1
                </span>
                <h3>Biniş kaydedilir</h3>
                <p>Çocuğunuz servise bindiğinde şoför ya da hostes biniş kaydını uygulamaya girer.</p>
              </li>
              <li className="step">
                <span className="step__num" aria-hidden="true">
                  2
                </span>
                <h3>Kaydı panelinizde görürsünüz</h3>
                <p>
                  Veli panelinizdeki <b>Bugünkü Servis</b> ekranında durum “Bindi” olarak görünür. Kaydın saatini{" "}
                  <b>Yoklama Geçmişi</b> ekranında bulursunuz.
                </p>
              </li>
              <li className="step">
                <span className="step__num" aria-hidden="true">
                  3
                </span>
                <h3>İniş kaydedilir</h3>
                <p>Çocuğunuz servisten indiğinde iniş kaydı girilir ve durum “İndi” olarak güncellenir.</p>
              </li>
            </ol>
            <p className="how__aside">
              Panelinizi açtığınızda en güncel kayıtları görürsünüz. Birden fazla çocuğunuz varsa üstteki seçiciden
              çocuğunuzu değiştirebilirsiniz.
            </p>
          </div>
        </section>

        <section className="live" id="konum" aria-labelledby="konum-baslik">
          <div className="wrap live__grid">
            <div className="live__copy">
              <p className="eyebrow eyebrow--dark">Servis yoldayken</p>
              <h2 id="konum-baslik">Servis yoldayken aracı haritada görün.</h2>
              <p className="section-lede">
                Sefer başladığında <b>Bugünkü Servis</b> ekranında bir harita açılır: aracın son konumu ve
                çocuğunuzun durağı aynı haritadadır; okulun konumu girilmişse okul da işaretlenir. Harita yaklaşık 15
                saniyede bir yenilenir; altında son konumun saati ve ne kadar önce güncellendiği yazar.
              </p>
              <ul className="live__facts">
                <li>
                  Şoför sefer sırasında uygulamada konum paylaşımını açar. Paylaşım açık kaldıkça konum, araç ilerledikçe
                  ve en geç yaklaşık 15 saniyede bir gönderilir.
                </li>
                <li>Şoförün bağlantısı koparsa konumlar telefonunda bekletilir, bağlantı gelince gönderilir.</li>
                <li>Haritada yalnızca kendi çocuğunuzun durağı görünür; diğer öğrencilerin durakları gösterilmez.</li>
                <li>Konum 90 saniyeden uzun süre gelmezse “Bağlantı yok” uyarısını görürsünüz.</li>
                <li>Konum yalnızca yoldaki seferlerde gösterilir. “Haritada aç” bağlantısı son konumu yeni sekmede açar.</li>
              </ul>
            </div>
            <LiveLocationPreview />
          </div>
        </section>

        <section className="more" id="panelde" aria-labelledby="panelde-baslik">
          <div className="wrap">
            <p className="eyebrow eyebrow--dark">Veli panelinizde</p>
            <h2 id="panelde-baslik">Geçmiş kayıtlar ve ödemeler de aynı yerde.</h2>
            <div className="more__grid">
              <article className="feature" aria-labelledby="yg-baslik">
                <div className="feature__text">
                  <h3 id="yg-baslik">Yoklama Geçmişi</h3>
                  <p>
                    Seçtiğiniz tarih aralığındaki biniş ve iniş kayıtlarını saatleriyle görürsünüz. Bir kayıtta hata
                    olduğunu düşünüyorsanız o gün için <b>“İnceleme iste”</b> diyebilirsiniz.
                  </p>
                </div>
                <div className="mini" role="group" aria-labelledby="yg-etiket">
                  <p className="sample-tag" id="yg-etiket">
                    Örnek kayıtlar
                  </p>
                  <div className="mini__range" aria-hidden="true">
                    <span>
                      Başlangıç <b className="mono">01.11</b>
                    </span>
                    <span>
                      Bitiş <b className="mono">30.11</b>
                    </span>
                  </div>
                  <ul className="days">
                    {[
                      ["27 Kasım", "07:41", "08:05", false],
                      ["26 Kasım", "07:43", "08:07", false],
                      ["25 Kasım", "07:40", "08:04", true],
                    ].map(([day, on, off, review]) => (
                      <li className="day" key={day}>
                        <div className="day__head">
                          <b>{day}</b>
                          <span className="badge badge--info">İndi</span>
                        </div>
                        <div className="day__events">
                          <span className="ev ev--ok">
                            Biniş <span className="mono">{on}</span>
                          </span>
                          <span className="ev ev--info">
                            İniş <span className="mono">{off}</span>
                          </span>
                        </div>
                        {review ? <span className="day__action">İnceleme iste</span> : null}
                      </li>
                    ))}
                  </ul>
                </div>
              </article>

              <article className="feature" aria-labelledby="oe-baslik">
                <div className="feature__text">
                  <h3 id="oe-baslik">Ödemeler ve Ekstre</h3>
                  <p>
                    Sözleşme özetini, aylık tahakkukları, kurumun kaydettiği ödemeleri ve güncel bakiyeyi görürsünüz.
                    Ödemelerin makbuzunu ve ekstrenizi açıp yazdırabilirsiniz.
                  </p>
                  <p className="feature__note">Ödemeler panelden yapılmaz; servis firmanız tarafından kaydedilir.</p>
                </div>
                <div className="mini" role="group" aria-labelledby="oe-etiket">
                  <p className="sample-tag" id="oe-etiket">
                    Örnek görünüm
                  </p>
                  <div className="mini__title">
                    <b>Sözleşme özeti</b>
                    <span className="badge badge--ok">Aktif</span>
                  </div>
                  <dl className="sum">
                    <div>
                      <dt>Aylık ücret</dt>
                      <dd className="mono">— TL</dd>
                    </div>
                    <div>
                      <dt>İndirim</dt>
                      <dd className="mono">— TL</dd>
                    </div>
                    <div>
                      <dt>Dönem</dt>
                      <dd>01.09 – süresiz</dd>
                    </div>
                    <div>
                      <dt>Güncel bakiye</dt>
                      <dd className="mono">— TL</dd>
                    </div>
                  </dl>
                  <ul className="ledger">
                    <li>
                      <span>Tahakkuk · Kasım</span>
                    </li>
                    <li>
                      <span>Ödeme · Havale/EFT</span>
                      <span className="ledger__btn">Makbuz</span>
                    </li>
                  </ul>
                  <span className="mini__btn">Ekstreyi aç / yazdır</span>
                  <p className="mini__foot">
                    Tutarlar bu önizlemede gösterilmez; panelde kendi sözleşme bilgileriniz görünür.
                  </p>
                </div>
              </article>
            </div>
          </div>
        </section>

        <section className="faq" id="sss" aria-labelledby="sss-baslik" tabIndex={-1}>
          <div className="wrap faq__grid">
            <div>
              <p className="eyebrow eyebrow--dark">Merak edilenler</p>
              <h2 id="sss-baslik">Sık sorulan sorular</h2>
            </div>
            <div className="faq__list">
              <details>
                <summary>Hesabıma nasıl erişirim?</summary>
                <div className="faq__body">
                  <p>
                    Veli hesabı iki yoldan açılır: servis firmanızın yöneticisi hesabınızı oluşturur ya da siz kayıt
                    talebi bırakırsınız. Hesabınız açıldıktan sonra “Giriş” sayfasında e-posta adresinizi ve şifrenizi
                    yazarak giriş yapın.
                  </p>
                  <p>
                    Kayıt talebi için bu sayfadaki ya da giriş sayfasındaki <b>“Kayıt talebi bırakın”</b> bağlantısını
                    kullanın. E-postanıza gelen doğrulama bağlantısında şifrenizi belirlersiniz; talebiniz
                    ardından kurum yöneticisinin onayına gider. Onaylandığında giriş yapabilirsiniz.
                  </p>
                </div>
              </details>
              <details>
                <summary>Hangi bilgileri görebilirim?</summary>
                <div className="faq__body">
                  <p>Yalnızca hesabınıza bağlı çocuklarınızın bilgilerini görürsünüz:</p>
                  <ul>
                    <li>
                      <b>Bugünkü Servis:</b> gidiş ve dönüş servisi, durağınız, durakta planlanan saat, seferin
                      durumu ve çocuğunuzun “Bindi” ya da “İndi” durumu.
                    </li>
                    <li>
                      <b>Servis yoldayken:</b> aracın son konumu ile çocuğunuzun durağını gösteren harita, konumun saati
                      ve ne kadar önce güncellendiği.
                    </li>
                    <li>
                      <b>Yoklama Geçmişi:</b> seçtiğiniz tarih aralığındaki biniş ve iniş kayıtları, saatleriyle
                      birlikte.
                    </li>
                    <li>
                      <b>Ödemeler ve Ekstre:</b> servis ücreti, ödeme ve ekstre bilgileri.
                    </li>
                  </ul>
                  <p>
                    Çocuğunuz servise binmeyecekse “Servise binmeyecek” bildirimini panelden iletebilirsiniz. Bir
                    kayıtta hata olduğunu düşünüyorsanız Yoklama Geçmişi’nden inceleme isteyebilirsiniz.
                  </p>
                </div>
              </details>
              <details>
                <summary>Giriş yapamazsam ne yapmalıyım?</summary>
                <div className="faq__body">
                  <p>
                    Şifrenizi hatırlamıyorsanız giriş sayfasındaki <b>“Şifremi unuttum”</b> bağlantısına tıklayın ve
                    hesabınıza kayıtlı e-posta adresini yazın. Hesabınız varsa adresinize bir şifre sıfırlama
                    bağlantısı gönderilir. Bağlantı sınırlı süre geçerlidir.
                  </p>
                  <p>
                    Çok fazla deneme yaptıysanız bir süre bekleyip tekrar deneyin. Hesabınızın pasif olduğu uyarısını
                    görürseniz servis firmanızın yöneticisiyle iletişime geçin.
                  </p>
                </div>
              </details>
            </div>
          </div>
        </section>

        <section className="signup" id="kayit-talebi" aria-labelledby="kayit-baslik">
          <div className="wrap">
            <div className="signup__card">
              <div className="signup__intro">
                <p className="eyebrow eyebrow--dark">Hesabınız yok mu?</p>
                <h2 id="kayit-baslik">Kayıt talebi bırakın.</h2>
                <p>Hesaplar kurum yöneticisinin onayıyla açılır. Talebiniz şu adımlardan geçer:</p>
              </div>
              <ol className="signup__steps">
                <li>
                  <h3>Talebi gönderin</h3>
                  <p>“Kayıt talebi bırakın” sayfasında adınızı, soyadınızı ve e-posta adresinizi yazın.</p>
                </li>
                <li>
                  <h3>E-postanızı doğrulayın</h3>
                  <p>
                    Gelen e-postadaki doğrulama bağlantısını açın ve şifrenizi orada belirleyin. Bağlantı 24 saat
                    geçerlidir.
                  </p>
                </li>
                <li>
                  <h3>Yönetici onayını bekleyin</h3>
                  <p>
                    Doğrulamadan sonra talebiniz kurum yöneticisinin onayına düşer. Onaylandığında giriş
                    yapabilirsiniz.
                  </p>
                </li>
                <li>
                  <h3>Öğrencinizi ekleyin</h3>
                  <p>
                    Giriş yaptıktan sonra panelden öğrenci bilgilerinizi girersiniz. Başvurunuz onaylandığında servis
                    bilgisi panelinizde görünür.
                  </p>
                </li>
              </ol>
              <Link className="btn btn--navy signup__cta" href="/kayit-talebi">
                Kayıt talebi bırakın
              </Link>
            </div>
          </div>
        </section>

        <section className="team" aria-labelledby="ekip-baslik">
          <div className="wrap team__inner">
            <div>
              <h2 id="ekip-baslik">Servis firması ekibinde misiniz?</h2>
              <p>
                Yönetici, şoför ve hostesler de aynı giriş sayfasını kullanır. Giriş yaptığınızda rolünüzün ekranı
                açılır.
              </p>
            </div>
            <ul className="team__roles">
              <li>
                <b>Yönetici</b>
                <span>Günlük operasyon, talepler ve finans tek ekranda.</span>
              </li>
              <li>
                <b>Şoför ve hostes</b>
                <span>Bugünkü sefer, yoklama ve konum paylaşımı.</span>
              </li>
            </ul>
            <Link className="team__link" href="/login">
              Ekip girişi <span aria-hidden="true">→</span>
            </Link>
          </div>
        </section>

        <section className="closing" aria-labelledby="kapanis-baslik">
          <div className="wrap closing__inner">
            <h2 id="kapanis-baslik">Bugünkü servis bilgisi veli panelinizde.</h2>
            <p>Hesabınız varsa e-posta adresiniz ve şifrenizle giriş yapın; yoksa kayıt talebi bırakın.</p>
            <div className="closing__actions">
              <Link className="btn btn--amber btn--lg" href="/login">
                Giriş
                <ArrowIcon />
              </Link>
              <Link className="btn btn--ghost btn--lg" href="/kayit-talebi">
                Kayıt ol
              </Link>
            </div>
          </div>
        </section>
      </main>

      <footer className="footer">
        <div className="wrap footer__grid">
          <div className="footer__brand">
            <b>ServisFlow</b>
            <p>Okul servisinin günü, herkes için tek ekranda.</p>
          </div>
          <section className="footer__col" aria-labelledby="iletisim-baslik">
            <h2 id="iletisim-baslik">İletişim</h2>
            <p className="footer__hint">
              Hesabınız, ücretler veya servis saatleri için servis firmanızla iletişime geçin.
            </p>
            <ContactList />
          </section>
          <nav className="footer__col" aria-labelledby="hizli-baslik">
            <h2 id="hizli-baslik">Hızlı bağlantılar</h2>
            <ul className="footer__links">
              <li>
                <Link href="/login">Giriş</Link>
              </li>
              <li>
                <Link href="/sifremi-unuttum">Şifremi unuttum</Link>
              </li>
              <li>
                <Link href="/kayit-talebi">Kayıt talebi bırakın</Link>
              </li>
              <li>
                <a href="#sss">Sık sorulan sorular</a>
              </li>
            </ul>
          </nav>
        </div>
        <div className="wrap footer__bottom">
          <span>Önizlemelerdeki kayıtlar örnektir.</span>
        </div>
      </footer>
    </div>
  );
}
