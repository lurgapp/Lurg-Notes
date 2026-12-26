import { ArrowDown, ArrowRight, Check, LockKeyhole } from "lucide-react";
import { PublicFooter, PublicHeader } from "@/components/PublicChrome";
import { buildMetadata } from "@/lib/seo";
import "./notes-landing.css";

export const metadata = buildMetadata({
  site: "main",
  title: "Lurg Notes — место для ваших мыслей",
  description:
    "Заметки для Android с локальным редактором, Markdown и зашифрованной синхронизацией.",
});

export default function NotesLandingPage() {
  return (
    <div className="lurgSite lnPage">
      <PublicHeader product="Notes" />
      <main>
        <section className="lnWrap lnHero">
          <h1 className="lnH1">Мысль пришла. Пусть останется.</h1>
          <p className="lnLead">
            Записывайте идеи, стройте планы и освобождайте голову. Локальный
            редактор, Markdown и зашифрованная синхронизация для Android.
          </p>
          <a className="lnBtn" href="https://notes.lurg.pro/download/lurg-notes.apk">
            <span>Скачать Notes</span>
            <ArrowDown size={18} />
          </a>

          <div className="lnStage" aria-label="Пример редактора заметок">
            <div className="lnStageBar">
              <span>Все заметки · Моё пространство</span>
              <LockKeyhole size={16} aria-hidden="true" />
            </div>
            <h2 className="lnStageTitle">Чуть больше простого.</h2>
            <p className="lnBody">
              Место, куда можно вернуться, когда мыслей слишком много.
            </p>
            <div className="lnChecklist">
              <span className="lnCheck"><Check size={17} /> Записать новую идею</span>
              <span className="lnCheck"><Check size={17} /> Найти время для прогулки</span>
              <span className="lnCheck"><Check size={17} /> Начать маленький проект</span>
            </div>
            <blockquote className="lnQuote">
              Не обязательно всё помнить. Достаточно сохранить.
            </blockquote>
          </div>
        </section>

        <section className="lnSection">
          <div className="lnWrap">
            <h2 className="lnH2">Сначала на устройстве</h2>
            <div className="lnRows">
              <div className="lnRow">
                <h3 className="lnH3">Работает без интернета</h3>
                <p className="lnBody">
                  Пишите и редактируйте без сети. Когда связь появится,
                  приложение продолжит синхронизацию.
                </p>
              </div>
              <div className="lnRow">
                <h3 className="lnH3">Шифрование перед отправкой</h3>
                <p className="lnBody">
                  Синхронизируемый текст шифруется на устройстве. Сохраните ключ
                  восстановления для подключения других устройств.
                </p>
              </div>
              <div className="lnRow">
                <h3 className="lnH3">Формат, который остаётся с вами</h3>
                <p className="lnBody">
                  Чек-листы, таблицы и Markdown. Экспортируйте заметки и
                  открывайте их в другом редакторе.
                </p>
              </div>
            </div>
          </div>
        </section>

        <section className="lnSection lnSurfaceBand">
          <div className="lnWrap lnSplit">
            <h2 className="lnH2">От мысли к связанным знаниям</h2>
            <div className="lnSplitStack">
              <p className="lnBody">
                Выберите текст для анализа ИИ, просмотрите предложенные факты и
                решите, что добавить в Lurg Graph. AI-провайдер получает
                выбранный текст при запуске анализа.
              </p>
              <a className="lnLink" href="https://graph.lurg.pro">
                Познакомиться с Graph <ArrowRight size={16} />
              </a>
            </div>
          </div>
        </section>

        <section className="lnSection">
          <div className="lnWrap lnSplit">
            <h2 className="lnH2">Сохраните ключ восстановления</h2>
            <div className="lnSplitStack">
              <p className="lnBody">
                Фото пока остаются на этом устройстве. Между устройствами
                синхронизируются текст и структура заметки.
              </p>
              <p className="lnBody">
                Шифрование защищает ваши документы. Ключ понадобится, если вы
                потеряете доступ к устройству. Пароль от Lurg ID не заменяет
                этот ключ.
              </p>
              <a
                className="lnLink"
                href="https://docs.lurg.pro/docs/lurg-notes-e2ee-v2"
              >
                О шифровании заметок <ArrowRight size={16} />
              </a>
            </div>
          </div>
        </section>
      </main>
      <PublicFooter />
    </div>
  );
}
